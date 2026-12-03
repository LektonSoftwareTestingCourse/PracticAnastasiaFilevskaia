package com.processing.apitests.internal;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Specs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;

/**
 * POST /api/internal/route (api-spec.md §7) — внутренний эндпоинт Switch, в который Gateway
 * переписывает POST /api/transactions (RewritePath в application.yml gateway).
 */
@DisplayName("Switch (internal): POST /api/internal/route")
class SwitchRouteApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: прямой вызов маршрутизации даёт тот же результат, что и через Gateway")
    void routeApprovesPurchase() {
        // given
        String pan = CardFactory.activeCard(10_000);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan).amount(1_000);

        // when
        var response = given().spec(Specs.SWITCH).body(request.build()).when().post("/api/internal/route");

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"))
                .body("stan", equalTo(request.stan()))
                .body("rrn", matchesPattern("\\d{12}"));
    }

    @Test
    @DisplayName("Принадлежность отказа: Switch не валидирует PAN — «123» уходит в маршрутизацию и даёт 14, а не 400 (валидация — зона Gateway)")
    void switchDoesNotValidateInput() {
        // given
        var body = AuthRequestBuilder.purchase("123").build();

        // when
        var response = given().spec(Specs.SWITCH).body(body).when().post("/api/internal/route");

        // then — RoutingService: PAN короче 6 символов -> UnknownBinException -> AuthorizationResponse.unknownBin
        response.then()
                .statusCode(200)
                .body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo("14"))
                .body("declineReason", equalTo("CARD_NOT_FOUND"))
                .body("mti", equalTo("0110"));
    }

    @Test
    @DisplayName("400: нечитаемое тело — стандартная ошибка Spring Boot без serviceName (отличается от VALIDATION_ERROR Gateway)")
    void malformedBodyIsRejectedBySwitchFramework() {
        // given
        var request = given().spec(Specs.SWITCH).body("{");

        // when
        var response = request.when().post("/api/internal/route");

        // then
        response.then()
                .statusCode(400)
                .body("status", equalTo(400))
                .body("error", equalTo("Bad Request"))
                .body("path", equalTo("/api/internal/route"));
    }
}
