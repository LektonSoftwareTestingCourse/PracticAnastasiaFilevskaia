package com.processing.apitests.internal;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;

/**
 * Внутренние эндпоинты Authorization (порт 8083). api-spec.md §7 декларирует только 200;
 * HTTP-статусы отказов задекларированы в @ApiResponses AuthControllerImpl — расхождение описано в отчёте.
 * Switch читает тело при любом статусе, поэтому через Gateway всегда 200.
 */
@DisplayName("Authorization (internal): /api/internal/authorize, /api/internal/rollback")
class AuthorizationInternalApiTest extends BaseApiTest {

    private static Map<String, Object> authorizeBody(String pan, long amount) {
        return AuthRequestBuilder.purchase(pan).amount(amount).issuer(TestData.BIN_ISSUER).build();
    }

    private static Map<String, Object> rollbackBody(String rrn, String pan, long amount) {
        return Map.of("rrn", rrn, "pan", pan, "amount", BigDecimal.valueOf(amount));
    }

    @Test
    @DisplayName("200 APPROVED: средства зарезервированы в Card Management")
    void authorizeApproves() {
        // given
        String pan = CardFactory.activeCard(10_000, 5_000, 50_000);

        // when
        var response = given().spec(Specs.AUTHORIZATION).body(authorizeBody(pan, 1_000))
                .when().post("/api/internal/authorize");

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"))
                .body("rrn", matchesPattern("\\d{12}"))
                .body("authCode", matchesPattern("[0-9A-Z]{6}"))
                .body("processingTimeMs", greaterThanOrEqualTo(0));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(9_000)));
    }

    @ParameterizedTest(name = "{0} -> HTTP {1}, {2} {3}")
    @CsvSource({
            "UNKNOWN_CARD, 404, 14, CARD_NOT_FOUND",
            "BLOCKED,      403, 05, CARD_BLOCKED",
            "INACTIVE,     403, 05, CARD_INACTIVE",
            "EXPIRED,      403, 54, CARD_EXPIRED",
            "NO_FUNDS,     422, 51, INSUFFICIENT_FUNDS",
            "OVER_LIMIT,   400, 61, EXCEEDS_AMOUNT_LIMIT"
    })
    @DisplayName("4xx: каждому бизнес-отказу свой HTTP-статус (AuthControllerImpl.authorize); тело — AuthorizationResponse")
    void authorizeDeclineStatuses(String scenario, int httpStatus, String code, String reason) {
        // given — карта: баланс 10000, дневной лимит 5000
        String pan = "UNKNOWN_CARD".equals(scenario)
                ? TestData.panWithBin(TestData.BIN)
                : CardFactory.activeCard(10_000, 5_000, 50_000);
        long amount = switch (scenario) {
            case "NO_FUNDS" -> 20_000;
            case "OVER_LIMIT" -> 6_000;
            default -> 1_000;
        };
        if (scenario.equals("BLOCKED") || scenario.equals("INACTIVE") || scenario.equals("EXPIRED")) {
            CardFactory.setStatus(pan, scenario);
        }

        // when
        var response = given().spec(Specs.AUTHORIZATION).body(authorizeBody(pan, amount))
                .when().post("/api/internal/authorize");

        // then
        response.then()
                .statusCode(httpStatus)
                .body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo(code))
                .body("declineReason", equalTo(reason))
                .body("rrn", nullValue());
    }

    @Test
    @DisplayName("400: без issuerId (его проставляет Switch) — стандартная ошибка Spring, решение не принимается")
    void authorizeRequiresIssuerId() {
        // given
        String pan = CardFactory.activeCard(10_000);
        var body = AuthRequestBuilder.purchase(pan).build();

        // when
        var response = given().spec(Specs.AUTHORIZATION).body(body).when().post("/api/internal/authorize");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Bad Request"))
                .body("path", equalTo("/api/internal/authorize"));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(10_000)));
    }

    @Test
    @DisplayName("Откат: 200 и баланс восстановлен; повтор — 409 ALREADY_ROLLED_BACK, баланс не меняется (TC-AUTH-EC-12, 13)")
    void rollbackOnceThenConflict() {
        // given
        String pan = CardFactory.activeCard(10_000, 5_000, 50_000);
        String rrn = given().spec(Specs.AUTHORIZATION).body(authorizeBody(pan, 3_000))
                .when().post("/api/internal/authorize")
                .then().statusCode(200).extract().path("rrn");

        // when
        var first = given().spec(Specs.AUTHORIZATION).body(rollbackBody(rrn, pan, 3_000))
                .when().post("/api/internal/rollback");
        var repeated = given().spec(Specs.AUTHORIZATION).body(rollbackBody(rrn, pan, 3_000))
                .when().post("/api/internal/rollback");

        // then
        first.then()
                .statusCode(200)
                .body("rrn", equalTo(rrn))
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"))
                .body("declineReason", nullValue());
        repeated.then()
                .statusCode(409)
                .body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo("05"))
                .body("declineReason", equalTo("ALREADY_ROLLED_BACK"));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(10_000)));
    }

    @Test
    @DisplayName("404 TRANSACTION_NOT_FOUND: откат по неизвестному RRN (TC-AUTH-EC-14)")
    void rollbackUnknownRrn() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given().spec(Specs.AUTHORIZATION).body(rollbackBody(TestData.rrn(), pan, 100))
                .when().post("/api/internal/rollback");

        // then
        response.then()
                .statusCode(404)
                .body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo("14"))
                .body("declineReason", equalTo("TRANSACTION_NOT_FOUND"));
    }

    @Test
    @DisplayName("400: RRN не из 12 цифр (RollbackRequest @Rrn)")
    void rollbackRejectsInvalidRrn() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given().spec(Specs.AUTHORIZATION).body(rollbackBody("12345678901", pan, 100))
                .when().post("/api/internal/rollback");

        // then
        response.then().statusCode(400).body("path", equalTo("/api/internal/rollback"));
    }
}
