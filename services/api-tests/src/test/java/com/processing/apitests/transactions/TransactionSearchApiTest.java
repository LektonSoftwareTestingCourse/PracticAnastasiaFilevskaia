package com.processing.apitests.transactions;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Journal;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * GET /api/transactions/search (api-spec.md §3, openapi.yaml). Фильтры объединяются через AND.
 *
 * Набор данных класса создаётся один раз через API и только читается тестами;
 * изоляция от чужих записей — уникальный PAN, который передаётся в каждом запросе.
 *   T1: 2025-03-10, merchant M1, mcc 5411, 1000    -> APPROVED
 *   T2: 2025-03-11, merchant M2, mcc 5812, 1000000 -> DECLINED INSUFFICIENT_FUNDS (баланс 100000)
 *   T3: 2025-03-12, merchant M1, mcc 5411, 2000    -> APPROVED (создана последней)
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Transactions: поиск, фильтры и пагинация")
class TransactionSearchApiTest extends BaseApiTest {

    private String pan;
    private String merchant1;
    private String stan1;
    private String stan2;
    private String stan3;

    @BeforeAll
    void createDataset() {
        pan = CardFactory.activeCard(100_000);
        merchant1 = TestData.merchantId();
        String merchant2 = TestData.merchantId();
        stan1 = send(AuthRequestBuilder.purchase(pan).amount(1_000).merchant(merchant1).mcc("5411")
                .at(TestData.at(LocalDate.of(2025, 3, 10), 10)), "APPROVED");
        stan2 = send(AuthRequestBuilder.purchase(pan).amount(1_000_000).merchant(merchant2).mcc("5812")
                .at(TestData.at(LocalDate.of(2025, 3, 11), 10)), "DECLINED");
        stan3 = send(AuthRequestBuilder.purchase(pan).amount(2_000).merchant(merchant1).mcc("5411")
                .at(TestData.at(LocalDate.of(2025, 3, 12), 10)), "APPROVED");
        // Запись в журнал асинхронна: ждём все три (RabbitMQ + запись в БД — сотни мс, 15 с — с запасом)
        await("три транзакции набора в журнале")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .until(() -> Journal.countByPan(pan), equalTo(3));
    }

    private static String send(AuthRequestBuilder request, String expectedStatus) {
        given().spec(Specs.GATEWAY).body(request.build()).when().post("/api/transactions")
                .then().statusCode(200).body("status", equalTo(expectedStatus));
        return request.stan();
    }

    private RequestSpecification searchByPan() {
        return given().spec(Specs.GATEWAY).queryParam("pan", pan);
    }

    Stream<Arguments> pairwiseFilters() {
        // Попарное покрытие 4 параметров: status(—/APPROVED/DECLINED) × dateFrom(—/11) × dateTo(—/11) × merchantId(—/M1).
        // 6 строк покрывают все пары значений (проверено вручную, таблица в отчёте, раздел 5).
        String d11 = "2025-03-11";
        return Stream.of(
                Arguments.of(null, null, null, false, List.of(stan1, stan2, stan3)),
                Arguments.of(null, d11, d11, true, List.of()),
                Arguments.of("APPROVED", null, d11, true, List.of(stan1)),
                Arguments.of("APPROVED", d11, null, false, List.of(stan3)),
                Arguments.of("DECLINED", null, d11, false, List.of(stan2)),
                Arguments.of("DECLINED", d11, null, true, List.of())
        );
    }

    @ParameterizedTest(name = "status={0}, dateFrom={1}, dateTo={2}, merchantM1={3} -> {4}")
    @MethodSource("pairwiseFilters")
    @DisplayName("200: попарные комбинации фильтров, включая пустую выборку")
    void pairwiseFilterCombinations(String status, String dateFrom, String dateTo, boolean byMerchant,
                                    List<String> expectedStans) {
        // given
        RequestSpecification request = searchByPan();
        if (status != null) {
            request.queryParam("status", status);
        }
        if (dateFrom != null) {
            request.queryParam("dateFrom", dateFrom);
        }
        if (dateTo != null) {
            request.queryParam("dateTo", dateTo);
        }
        if (byMerchant) {
            request.queryParam("merchantId", merchant1);
        }

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        var then = response.then()
                .statusCode(200)
                .body("total", equalTo(expectedStans.size()))
                .body("transactions", hasSize(expectedStans.size()));
        if (expectedStans.isEmpty()) {
            then.body("transactions", empty());
        } else {
            then.body("transactions.stan", containsInAnyOrder(expectedStans.toArray()));
        }
    }

    @ParameterizedTest(name = "{0}={1} -> {2} записей")
    @CsvSource({
            "mcc,      5812,   1",
            "mcc,      5411,   2",
            "issuerId, ISS001, 3",
            "issuerId, ISS002, 0"
    })
    @DisplayName("200: фильтры mcc и issuerId (openapi.yaml), в т.ч. пустая выборка")
    void singleValueFilters(String param, String value, int expected) {
        // given
        var request = searchByPan().queryParam(param, value);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(200)
                .body("total", equalTo(expected))
                .body("transactions", hasSize(expected));
    }

    @ParameterizedTest(name = "declineReason=\"{0}\"")
    @ValueSource(strings = {"INSUFFICIENT_FUNDS", "insufficient funds", "Insufficient", "funds"})
    @DisplayName("200: полнотекстовый поиск по причине отказа нормализует _ и регистр (openapi.yaml, миграция V2 logger)")
    void declineReasonFullTextSearch(String query) {
        // given
        var request = searchByPan().queryParam("declineReason", query);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(200)
                .body("total", equalTo(1))
                .body("transactions[0].stan", equalTo(stan2))
                .body("transactions[0].declineReason", equalTo("INSUFFICIENT_FUNDS"));
    }

    @Test
    @DisplayName("200: declineReason без совпадений — пустая выборка")
    void declineReasonWithoutMatches() {
        // given
        var request = searchByPan().queryParam("declineReason", "blocked");

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then().statusCode(200).body("total", equalTo(0)).body("transactions", empty());
    }

    @Test
    @DisplayName("GPath: отбор своей отклонённой записи внутри ответа")
    void gpathFindsDeclinedRecord() {
        // given
        var request = searchByPan();

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(200)
                .body("transactions.findAll { it.status == 'DECLINED' }.stan", containsInAnyOrder(stan2))
                .body("transactions.findAll { it.status == 'APPROVED' }.authCode", everyItem(org.hamcrest.Matchers.matchesPattern("[0-9A-Z]{6}")));
    }

    @ParameterizedTest(name = "limit={0}, offset={1} -> страница {2}, total 3")
    @CsvSource({
            "1,   0, 1",
            "2,   2, 1",
            "2,   3, 0",
            "500, 0, 3"
    })
    @DisplayName("200: пагинация; total не зависит от страницы; limit 500 — верхняя граница")
    void pagination(int limit, int offset, int pageSize) {
        // given
        var request = searchByPan().queryParam("limit", limit).queryParam("offset", offset);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(200)
                .body("total", equalTo(3))
                .body("transactions", hasSize(pageSize));
    }

    @Test
    @DisplayName("200: первая страница limit=1 — самая поздняя запись (сортировка createdAt DESC, OffsetBasedPageRequest)")
    void newestFirst() {
        // given
        var request = searchByPan().queryParam("limit", 1);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then().statusCode(200).body("transactions[0].stan", equalTo(stan3));
    }

    @Test
    @DisplayName("200: без параметров — limit по умолчанию 50 (api-spec.md)")
    void defaultLimitIs50() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(200)
                .body("total", greaterThanOrEqualTo(3))
                .body("transactions.size()", lessThanOrEqualTo(50));
    }

    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({
            "limit,    0,          limit",
            "limit,    501,        limit must not exceed 500",
            "limit,    abc,        limit",
            "offset,   -1,         offset",
            "status,   PENDING,    status",
            "dateFrom, 2025-13-01, dateFrom",
            "dateTo,   11.03.2025, dateTo"
    })
    @DisplayName("400: недопустимые значения параметров; сообщение называет параметр (TransactionFilter)")
    void invalidParameterValues(String param, String value, String messagePart) {
        // given
        var request = searchByPan().queryParam(param, value);

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Validation error"))
                .body("message", containsString(messagePart))
                .body("serviceName", equalTo("transaction-logger"));
    }

    @Test
    @DisplayName("400: некорректная комбинация dateFrom > dateTo (@ValidDateRange)")
    void dateFromAfterDateTo() {
        // given
        var request = searchByPan().queryParam("dateFrom", "2025-03-12").queryParam("dateTo", "2025-03-10");

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Validation error"))
                .body("serviceName", equalTo("transaction-logger"));
    }

    @Test
    @KnownDefect("D7")
    @DisplayName("[D7] Ошибка dateFrom > dateTo называет нарушенное правило (сообщение сейчас пустое)")
    void dateRangeErrorExplainsRule() {
        // given
        var request = searchByPan().queryParam("dateFrom", "2025-03-12").queryParam("dateTo", "2025-03-10");

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then().statusCode(400).body("message", containsString("dateFrom"));
    }

    @Test
    @KnownDefect("D13")
    @DisplayName("[D13] pan не из 16 цифр отклоняется (openapi.yaml: pattern ^\\d{16}$)")
    void panFilterFormatIsValidated() {
        // given
        var request = given().spec(Specs.GATEWAY).queryParam("pan", "abc");

        // when
        var response = request.when().get("/api/transactions/search");

        // then
        response.then().statusCode(400);
    }
}
