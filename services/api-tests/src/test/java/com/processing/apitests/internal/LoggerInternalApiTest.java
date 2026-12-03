package com.processing.apitests.internal;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.Journal;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TransactionLogBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * POST /api/internal/log (api-spec.md §7) — сохранение транзакции в Transaction Logger.
 * Повторная доставка (InternalTransactionController, TransactionService.store):
 *   новый id                       -> 201 {id, status: "stored"};
 *   тот же id, те же данные        -> 200 с существующей записью, дубликат не создаётся;
 *   тот же id, другие данные       -> 409 Transaction conflict, запись не меняется.
 */
@DisplayName("Transaction Logger (internal): POST /api/internal/log и повторная доставка")
class LoggerInternalApiTest extends BaseApiTest {

    @Test
    @DisplayName("201: новая транзакция сохранена, ответ ровно {id, status: stored}; запись находится поиском")
    void newTransactionIsStored() {
        // given
        TransactionLogBuilder transaction = TransactionLogBuilder.approved();

        // when
        var response = given().spec(Specs.LOGGER).body(transaction.build()).when().post("/api/internal/log");

        // then
        response.then()
                .statusCode(201)
                .body("$", aMapWithSize(2))
                .body("id", equalTo(transaction.id()))
                .body("status", equalTo("stored"));
        given().spec(Specs.GATEWAY).queryParam("pan", transaction.pan()).when().get("/api/transactions/search")
                .then().statusCode(200).body("total", equalTo(1)).body("transactions[0].id", equalTo(transaction.id()));
    }

    @Test
    @DisplayName("200: повтор того же сообщения возвращает существующую запись, дубликат не создаётся (идемпотентность)")
    void repeatedDeliveryIsIdempotent() {
        // given
        TransactionLogBuilder transaction = TransactionLogBuilder.approved();
        given().spec(Specs.LOGGER).body(transaction.build()).when().post("/api/internal/log").then().statusCode(201);

        // when
        var repeated = given().spec(Specs.LOGGER).body(transaction.build()).when().post("/api/internal/log");

        // then
        repeated.then()
                .statusCode(200)
                .body("id", equalTo(transaction.id()))
                .body("stan", equalTo(transaction.stan()))
                .body("pan", equalTo(transaction.pan()))
                .body("amount", Money.eq(15_000));
        // запись одна и остаётся одной: окно удержания исключает «догоняющий» дубль
        await("дубликат не появился")
                .during(Duration.ofSeconds(1))
                .atMost(Duration.ofSeconds(2))
                .pollInterval(Duration.ofMillis(250))
                .until(() -> Journal.countByPan(transaction.pan()), equalTo(1));
    }

    @Test
    @DisplayName("409: тот же id с другими данными — конфликт, сохранённая запись не меняется")
    void sameIdWithDifferentDataConflicts() {
        // given
        TransactionLogBuilder transaction = TransactionLogBuilder.approved();
        given().spec(Specs.LOGGER).body(transaction.build()).when().post("/api/internal/log").then().statusCode(201);
        var changed = transaction.build();
        changed.put("amount", BigDecimal.valueOf(99_999));

        // when
        var response = given().spec(Specs.LOGGER).body(changed).when().post("/api/internal/log");

        // then
        response.then()
                .statusCode(409)
                .body("error", equalTo("Transaction conflict"))
                .body("message", equalTo("Transaction with id " + transaction.id() + " already exists with different data"))
                .body("serviceName", equalTo("transaction-logger"))
                .body("retryAfterMs", equalTo("0"));
        given().spec(Specs.GATEWAY).queryParam("pan", transaction.pan()).when().get("/api/transactions/search")
                .then().body("total", equalTo(1)).body("transactions[0].amount", Money.eq(15_000));
    }

    static Stream<Arguments> invalidTransactions() {
        return Stream.of(
                Arguments.of("stan", "12345", "stan: stan must be exactly 6 digits"),
                Arguments.of("pan", "123", "pan: PAN number must contain exactly 16 digits"),
                Arguments.of("amount", BigDecimal.ZERO, "amount: must be greater than 0"),
                Arguments.of("currencyCode", "64A", "currencyCode: currencyCode must be exactly 3 digits"),
                Arguments.of("terminalId", "TERM00001", "terminalId: size must be between 0 and 8"),
                Arguments.of("merchantId", "M123456789012345", "merchantId: size must be between 0 and 15"),
                Arguments.of("id", null, "id: must not be null")
        );
    }

    @ParameterizedTest(name = "{0} = {1} -> 400 \"{2}\"")
    @MethodSource("invalidTransactions")
    @DisplayName("400: ограничения TransactionRequest; сообщение называет поле и правило")
    void invalidTransactionIsRejected(String field, Object value, String message) {
        // given
        var body = TransactionLogBuilder.approved().with(field, value).build();

        // when
        var response = given().spec(Specs.LOGGER).body(body).when().post("/api/internal/log");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Validation error"))
                .body("message", equalTo(message))
                .body("serviceName", equalTo("transaction-logger"));
    }

    @Test
    @DisplayName("400: недопустимое значение enum status — тело не читается")
    void unknownStatusIsRejected() {
        // given
        var body = TransactionLogBuilder.approved().with("status", "MAYBE").build();

        // when
        var response = given().spec(Specs.LOGGER).body(body).when().post("/api/internal/log");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Invalid request body"))
                .body("message", containsString("malformed"));
    }
}
