package com.processing.apitests.transactions;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Journal;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Сквозная цепочка Gateway → Switch → Authorization → Card Management, затем асинхронно
 * Switch → RabbitMQ → Transaction Logger → поиск через Gateway (architecture.md, sequence diagram).
 *
 * Границы ожидания: доставка через RabbitMQ и запись в PostgreSQL занимают сотни миллисекунд;
 * atMost 15 с покрывает холодный JIT в CI, pollInterval 300 мс — не больше ~50 запросов поиска.
 */
@DisplayName("Transactions: сквозная цепочка и асинхронные эффекты")
class TransactionFlowApiTest extends BaseApiTest {

    private static final Duration LOG_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration POLL = Duration.ofMillis(300);

    @Test
    @DisplayName("Одобренная транзакция через Gateway попадает в хранилище и находится поиском с теми же rrn, authCode, суммой")
    void approvedTransactionReachesJournal() {
        // given
        String pan = CardFactory.activeCard(50_000);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan).amount(12_345);
        var body = request.build();
        var authorization = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions")
                .then().statusCode(200).body("status", equalTo("APPROVED")).extract();
        String rrn = authorization.path("rrn");
        String authCode = authorization.path("authCode");
        String record = String.format("transactions.find { it.stan == '%s' }", request.stan());

        // when / then — эффект появляется асинхронно, ждём условие, а не фиксированную паузу
        await("транзакция в журнале")
                .atMost(LOG_TIMEOUT)
                .pollInterval(POLL)
                .untilAsserted(() -> given().spec(Specs.GATEWAY).queryParam("pan", pan)
                        .when().get("/api/transactions/search")
                        .then()
                        .statusCode(200)
                        .body("total", equalTo(1))
                        .body(record + ".rrn", equalTo(rrn))
                        .body(record + ".authCode", equalTo(authCode))
                        .body(record + ".status", equalTo("APPROVED"))
                        .body(record + ".amount", Money.eq(12_345))
                        .body(record + ".merchantId", equalTo(body.get("merchantId")))
                        .body(record + ".terminalId", equalTo(body.get("terminalId")))
                        .body(record + ".issuerId", equalTo(TestData.BIN_ISSUER))
                        .body(record + ".id", notNullValue())
                        .body(record + ".createdAt", notNullValue()));
    }

    @Test
    @DisplayName("Отклонённая транзакция тоже журналируется — с причиной отказа и без rrn/authCode")
    void declinedTransactionReachesJournal() {
        // given
        String pan = CardFactory.activeCard(1_000);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan).amount(5_000);
        given().spec(Specs.GATEWAY).body(request.build()).when().post("/api/transactions")
                .then().statusCode(200).body("declineReason", equalTo("INSUFFICIENT_FUNDS"));
        String record = String.format("transactions.find { it.stan == '%s' }", request.stan());

        // when / then
        await("отказ в журнале")
                .atMost(LOG_TIMEOUT)
                .pollInterval(POLL)
                .untilAsserted(() -> given().spec(Specs.GATEWAY).queryParam("pan", pan)
                        .when().get("/api/transactions/search")
                        .then()
                        .statusCode(200)
                        .body(record + ".status", equalTo("DECLINED"))
                        .body(record + ".declineReason", equalTo("INSUFFICIENT_FUNDS"))
                        .body(record + ".rrn", equalTo(null))
                        .body(record + ".authCode", equalTo(null)));
    }

    @Test
    @DisplayName("Отсутствие эффекта: отклонённый Gateway запрос не попадает в журнал (метод «маркера»)")
    void rejectedRequestNeverReachesJournal() {
        // given — отклоняемый запрос и следом валидный «маркер» по той же карте
        String pan = CardFactory.activeCard(10_000);
        AuthRequestBuilder rejected = AuthRequestBuilder.purchase(pan).amount(0);
        AuthRequestBuilder marker = AuthRequestBuilder.purchase(pan).amount(100);

        // when
        given().spec(Specs.GATEWAY).body(rejected.build()).when().post("/api/transactions")
                .then().statusCode(400);
        given().spec(Specs.GATEWAY).body(marker.build()).when().post("/api/transactions")
                .then().statusCode(200);

        // then — проверка отсутствия не сводится к «подождать и не найти»:
        // 1) дожидаемся маркера, отправленного позже: конвейер журнала доставил всё, что было до него;
        await("маркер в журнале").atMost(LOG_TIMEOUT).pollInterval(POLL)
                .until(() -> Journal.countByPan(pan), equalTo(1));
        // 2) окно удержания: в течение 2 с по карте так и остаётся одна запись — маркер, без отклонённого запроса
        await("отклонённый запрос не появился")
                .during(Duration.ofSeconds(2))
                .atMost(Duration.ofSeconds(3))
                .pollInterval(POLL)
                .until(() -> Journal.countByPan(pan), equalTo(1));
        given().spec(Specs.GATEWAY).queryParam("pan", pan).when().get("/api/transactions/search")
                .then()
                .body(String.format("transactions.findAll { it.stan == '%s' }", rejected.stan()), hasSize(0))
                .body(String.format("transactions.findAll { it.stan == '%s' }", marker.stan()), hasSize(1));
    }

    @Test
    @DisplayName("Отсутствие эффекта: отказ по лимиту не резервирует средства — баланс неизменен в окне ожидания")
    void declineDoesNotReserveFunds() {
        // given
        String pan = CardFactory.activeCard(10_000, 1_000, 10_000);

        // when
        given().spec(Specs.GATEWAY).body(AuthRequestBuilder.purchase(pan).amount(2_000).build())
                .when().post("/api/transactions")
                .then().statusCode(200).body("declineReason", equalTo("EXCEEDS_AMOUNT_LIMIT"));

        // then
        await("баланс не изменился")
                .during(Duration.ofSeconds(1))
                .atMost(Duration.ofSeconds(2))
                .pollInterval(POLL)
                .until(() -> CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(10_000)));
    }
}
