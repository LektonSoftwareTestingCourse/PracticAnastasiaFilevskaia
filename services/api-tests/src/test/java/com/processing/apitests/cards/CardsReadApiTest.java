package com.processing.apitests.cards;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;

@DisplayName("Cards: GET /api/cards/{pan}, GET /api/cards, кеш Gateway")
class CardsReadApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: карта по PAN совпадает с созданной (api-spec.md §2)")
    void getCardByPan() {
        // given
        String pan = CardFactory.activeCard(55_000, 10_000, 100_000);

        // when
        var response = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(200)
                .body("pan", equalTo(pan))
                .body("bin", equalTo("400000"))
                .body("status", equalTo("ACTIVE"))
                .body("availableBalance", Money.eq(55_000))
                .body("dailyLimit", Money.eq(10_000))
                .body("monthlyLimit", Money.eq(100_000));
    }

    @Test
    @DisplayName("Заголовок X-Cache: первый GET — MISS, повторный — HIT с тем же телом (ResponseCachingGatewayFilterFactory)")
    void gatewayCachesCardReads() {
        // given
        String pan = CardFactory.activeCard(1_000);

        // when
        var first = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);
        var second = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);

        // then
        first.then()
                .statusCode(200)
                .header("X-Cache", equalTo("MISS"))
                .contentType(ContentType.JSON)
                .body("pan", equalTo(pan));
        second.then()
                .statusCode(200)
                .header("X-Cache", equalTo("HIT"))
                .contentType(ContentType.JSON)
                .body("pan", equalTo(pan));
    }

    @Test
    @DisplayName("404: несуществующий PAN, ошибка принадлежит card-management")
    void getUnknownCard() {
        // given
        String pan = TestData.panWithBin(TestData.BIN);

        // when
        var response = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("CardNotFoundException"))
                .body("message", containsString("was not found"))
                .body("serviceName", equalTo("card-management"));
    }

    @ParameterizedTest(name = "PAN \"{0}\" -> 400")
    @ValueSource(strings = {"400000123456789", "40000012345678901", "400000123456789A"})
    @DisplayName("400: PAN не из 16 цифр (15, 17, буква) — @Pan в CardController")
    void getCardWithInvalidPan(String pan) {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("ConstraintViolationException"))
                .body("message", containsString("PAN number must contain exactly 16 digits"))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @DisplayName("200: список с фильтрами status + startDate находит свою карту (openapi.yaml GET /api/cards)")
    void listCardsFiltersByStatusAndDate() {
        // given
        String pan = CardFactory.activeCard(1_000);
        CardFactory.setStatus(pan, "BLOCKED");
        String startDate = Instant.now().minusSeconds(60).toString();

        // when
        var response = given()
                .spec(Specs.GATEWAY)
                .queryParam("status", "BLOCKED")
                .queryParam("startDate", startDate)
                .queryParam("limit", 500)
                .when()
                .get("/api/cards");

        // then
        response.then()
                .statusCode(200)
                .body("total", greaterThanOrEqualTo(1))
                .body("cards.status", everyItem(equalTo("BLOCKED")))
                .body(String.format("cards.findAll { it.pan == '%s' }", pan), hasSize(1));
    }

    @Test
    @DisplayName("200: limit=1 возвращает ровно одну карту")
    void listCardsRespectsLimit() {
        // given
        CardFactory.activeCard(1_000);

        // when
        var response = given().spec(Specs.GATEWAY).queryParam("limit", 1).when().get("/api/cards");

        // then
        response.then()
                .statusCode(200)
                .body("cards", hasSize(1))
                .body("total", greaterThanOrEqualTo(1));
    }

    @ParameterizedTest(name = "{0}={1} -> {2}")
    @CsvSource({
            "limit, 0,     400, must be greater than 0",
            "offset, -1,   400, Value can not be negative",
            "bin, 40000,   400, BIN number must contain exactly 6 digits",
            "limit, 10001, 413, Page limit (10001 received) can not be more than 10000"
    })
    @DisplayName("4xx: некорректные параметры списка карт (CardController, app.card-service.max-page-limit=10000)")
    void listCardsRejectsInvalidParams(String param, String value, int status, String message) {
        // given
        var request = given().spec(Specs.GATEWAY).queryParam(param, value);

        // when
        var response = request.when().get("/api/cards");

        // then
        response.then()
                .statusCode(status)
                .body("message", containsString(message))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @KnownDefect("D2")
    @DisplayName("[D2] Карта соответствует схеме Card: expiryDate в формате MMYY (api-spec.md, openapi.yaml)")
    void cardMatchesSchemaWithMmYyExpiry() {
        // given
        String pan = CardFactory.activeCard(1_000);

        // when
        var response = given().spec(Specs.CARDS).when().get("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(200)
                .body("expiryDate", matchesPattern("(0[1-9]|1[0-2])\\d{2}"))
                .body(matchesJsonSchemaInClasspath("schemas/card.json"));
    }

    @Test
    @KnownDefect("D5")
    @DisplayName("[D5] После одобренной транзакции Gateway отдаёт актуальный баланс, а не закешированный")
    void gatewayCacheIsInvalidatedByReservation() {
        // given — карта прочитана через Gateway и попала в кеш
        String pan = CardFactory.activeCard(10_000);
        given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan).then().statusCode(200);
        given().spec(Specs.GATEWAY)
                .body(AuthRequestBuilder.purchase(pan).amount(4_000).build())
                .when().post("/api/transactions")
                .then().statusCode(200).body("status", equalTo("APPROVED"));

        // when
        var response = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);

        // then — Authorization резервирует средства напрямую в Card Management, кеш Gateway не сбрасывается
        response.then()
                .statusCode(200)
                .body("availableBalance", Money.eq(6_000));
    }

    @Test
    @DisplayName("404: удалённая карта не возвращается API (openapi.yaml: DELETED не возвращается; @SQLRestriction в CardEntity)")
    void deletedCardIsNotFound() {
        // given
        String pan = CardFactory.activeCard(1_000);
        given().spec(Specs.GATEWAY).when().delete("/api/cards/{pan}", pan).then().statusCode(204);

        // when
        var response = given().spec(Specs.GATEWAY).when().get("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("CardNotFoundException"))
                .body("serviceName", equalTo("card-management"));
    }
}
