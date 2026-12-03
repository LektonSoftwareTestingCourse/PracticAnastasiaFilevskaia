package com.processing.apitests.dashboard;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Specs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.time.Instant;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.notNullValue;

@DisplayName("Dashboard: /api/dashboard/stats, /recent, /charts")
class DashboardApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: stats содержит все поля контракта; total = approved + declined, approvalRate в [0; 1] (api-spec.md §5)")
    void statsAreConsistent() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/dashboard/stats");

        // then
        var stats = response.then()
                .statusCode(200)
                .body("totalTransactions", greaterThanOrEqualTo(0))
                .body("approvedCount", greaterThanOrEqualTo(0))
                .body("declinedCount", greaterThanOrEqualTo(0))
                .body("approvalRate", notNullValue())
                .body("totalAmount", notNullValue())
                .body("averageAmount", notNullValue())
                .body("avgProcessingTimeMs", notNullValue())
                .body("transactionsPerMinute", greaterThanOrEqualTo(0))
                .extract();
        long total = ((Number) stats.path("totalTransactions")).longValue();
        long approved = ((Number) stats.path("approvedCount")).longValue();
        long declined = ((Number) stats.path("declinedCount")).longValue();
        double rate = ((Number) stats.path("approvalRate")).doubleValue();
        assertThat("total = approved + declined", total, equalTo(approved + declined));
        assertThat(rate, allOf(greaterThanOrEqualTo(0.0), lessThanOrEqualTo(1.0)));
    }

    @Test
    @DisplayName("Эффект: после новой транзакции totalTransactions растёт (асинхронно, через журнал)")
    void statsGrowAfterTransaction() {
        // given
        long before = ((Number) given().spec(Specs.GATEWAY).when().get("/api/dashboard/stats")
                .then().statusCode(200).extract().path("totalTransactions")).longValue();
        String pan = CardFactory.activeCard(10_000);

        // when
        given().spec(Specs.GATEWAY).body(AuthRequestBuilder.purchase(pan).build())
                .when().post("/api/transactions").then().statusCode(200);

        // then
        await("stats учли транзакцию")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> given().spec(Specs.GATEWAY).when().get("/api/dashboard/stats")
                        .then().statusCode(200).body("totalTransactions", greaterThan((int) before)));
    }

    @Test
    @DisplayName("200: recent без параметров — не больше 20 записей (limit по умолчанию)")
    void recentDefaultLimit() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/dashboard/recent");

        // then
        response.then().statusCode(200).body("size()", lessThanOrEqualTo(20));
    }

    @Test
    @DisplayName("200: recent содержит только что проведённую транзакцию (GPath по stan), limit=1 — ровно одна запись")
    void recentContainsOwnTransaction() {
        // given
        String pan = CardFactory.activeCard(10_000);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan);
        given().spec(Specs.GATEWAY).body(request.build()).when().post("/api/transactions").then().statusCode(200);

        // when / then
        await("транзакция в recent")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> given().spec(Specs.GATEWAY).queryParam("limit", 500)
                        .when().get("/api/dashboard/recent")
                        .then().statusCode(200)
                        .body(String.format("findAll { it.stan == '%s' }.pan", request.stan()), hasSize(1)));
        given().spec(Specs.GATEWAY).queryParam("limit", 1).when().get("/api/dashboard/recent")
                .then().statusCode(200).body("$", hasSize(1));
    }

    @ParameterizedTest(name = "limit={0} -> 400")
    @ValueSource(ints = {0, -1, 501})
    @DisplayName("400: recent limit в диапазоне 1…500 (DashboardController)")
    void recentRejectsLimitOutOfRange(int limit) {
        // given
        var request = given().spec(Specs.GATEWAY).queryParam("limit", limit);

        // when
        var response = request.when().get("/api/dashboard/recent");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Validation error"))
                .body("message", containsString("limit"))
                .body("serviceName", equalTo("transaction-logger"));
    }

    @ParameterizedTest(name = "granularity={0}")
    @ValueSource(strings = {"hour", "day"})
    @DisplayName("200: charts по часам и дням содержат свою транзакцию (openapi.yaml /api/dashboard/charts)")
    void chartsByGranularity(String granularity) {
        // given — своя транзакция: тест не зависит от того, есть ли в журнале чужие данные
        String pan = CardFactory.activeCard(10_000);
        given().spec(Specs.GATEWAY).body(AuthRequestBuilder.purchase(pan).build())
                .when().post("/api/transactions").then().statusCode(200);
        String from = Instant.now().minus(1, ChronoUnit.DAYS).toString();

        // when / then — запись попадает в журнал асинхронно, поэтому ждём появления корзины
        await("транзакция учтена в charts")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> given().spec(Specs.GATEWAY)
                        .queryParam("granularity", granularity)
                        .queryParam("from", from)
                        .when().get("/api/dashboard/charts")
                        .then()
                        .statusCode(200)
                        .body("size()", greaterThanOrEqualTo(1))
                        .body("[0].timestamp", notNullValue())
                        .body("[0].total", greaterThanOrEqualTo(1)));
    }

    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({
            "granularity, week",
            "from,        not-a-date"
    })
    @DisplayName("400: недопустимые параметры charts")
    void chartsRejectInvalidParams(String param, String value) {
        // given
        var request = given().spec(Specs.GATEWAY).queryParam(param, value);

        // when
        var response = request.when().get("/api/dashboard/charts");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Validation error"))
                .body("message", containsString(param));
    }
}
