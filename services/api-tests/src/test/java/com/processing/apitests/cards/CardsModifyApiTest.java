package com.processing.apitests.cards;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.equalTo;

@DisplayName("Cards: PATCH, DELETE /api/cards/{pan}, POST /api/cards/bulk-update")
class CardsModifyApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: PATCH меняет статус, лимиты и баланс (openapi.yaml PATCH /api/cards/{pan})")
    void patchChangesAllEditableFields() {
        // given
        String pan = CardFactory.activeCard(10_000, 1_000, 10_000);
        Map<String, Object> changes = Map.of(
                "status", "BLOCKED",
                "dailyLimit", BigDecimal.valueOf(100),
                "monthlyLimit", BigDecimal.valueOf(200),
                "availableBalance", BigDecimal.valueOf(300));

        // when
        var response = given().spec(Specs.GATEWAY).body(changes).when().patch("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(200)
                .body("pan", equalTo(pan))
                .body("status", equalTo("BLOCKED"))
                .body("dailyLimit", Money.eq(100))
                .body("monthlyLimit", Money.eq(200))
                .body("availableBalance", Money.eq(300));
    }

    @Test
    @DisplayName("200: частичный PATCH не трогает не переданные поля")
    void partialPatchKeepsOtherFields() {
        // given
        String pan = CardFactory.activeCard(10_000, 1_000, 10_000);

        // when
        var response = given()
                .spec(Specs.GATEWAY)
                .body(Map.of("dailyLimit", BigDecimal.valueOf(777)))
                .when()
                .patch("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo("ACTIVE"))
                .body("dailyLimit", Money.eq(777))
                .body("monthlyLimit", Money.eq(10_000))
                .body("availableBalance", Money.eq(10_000));
    }

    static Stream<Arguments> invalidPatches() {
        return Stream.of(
                // Card.withData: дневной лимит не может превышать месячный
                Arguments.of(Map.of("dailyLimit", BigDecimal.valueOf(20_000)),
                        "IllegalArgumentException", "Daily limit can not be larger than monthly limit"),
                // @NotNegative в PatchCardRequest
                Arguments.of(Map.of("dailyLimit", BigDecimal.valueOf(-1)),
                        "MethodArgumentNotValidException", "Value can not be negative"),
                Arguments.of(Map.of("monthlyLimit", BigDecimal.valueOf(-1)),
                        "MethodArgumentNotValidException", "Value can not be negative")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 {1}")
    @MethodSource("invalidPatches")
    @DisplayName("400: недопустимые значения PATCH, состояние карты не меняется")
    void patchRejectsInvalidValues(Map<String, Object> changes, String error, String message) {
        // given
        String pan = CardFactory.activeCard(10_000, 1_000, 10_000);

        // when
        var response = given().spec(Specs.GATEWAY).body(changes).when().patch("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo(error))
                .body("message", equalTo(message))
                .body("serviceName", equalTo("card-management"));
        given().spec(Specs.CARDS).when().get("/api/cards/{pan}", pan)
                .then().statusCode(200).body("dailyLimit", Money.eq(1_000)).body("monthlyLimit", Money.eq(10_000));
    }

    @Test
    @DisplayName("404: PATCH несуществующей карты")
    void patchUnknownCard() {
        // given
        String pan = TestData.panWithBin(TestData.BIN);

        // when
        var response = given().spec(Specs.GATEWAY).body(Map.of("status", "BLOCKED"))
                .when().patch("/api/cards/{pan}", pan);

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("CardNotFoundException"))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @DisplayName("204: DELETE без тела; повторный DELETE — 404, карта уже скрыта (@SQLRestriction)")
    void deleteCardThenRepeat() {
        // given
        String pan = CardFactory.activeCard(1_000);

        // when
        var first = given().spec(Specs.GATEWAY).when().delete("/api/cards/{pan}", pan);
        var second = given().spec(Specs.GATEWAY).when().delete("/api/cards/{pan}", pan);

        // then
        first.then().statusCode(204).body(blankOrNullString());
        second.then()
                .statusCode(404)
                .body("error", equalTo("CardNotFoundException"))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @DisplayName("200: bulk-update по списку PAN меняет статус ровно у переданных карт (CardController, нет в спецификации)")
    void bulkUpdateByPans() {
        // given
        String first = CardFactory.activeCard(1_000);
        String second = CardFactory.activeCard(1_000);
        Map<String, Object> body = Map.of("pans", List.of(first, second), "status", "INACTIVE");

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards/bulk-update");

        // then
        response.then().statusCode(200).body("updated", equalTo(2));
        given().spec(Specs.CARDS).when().get("/api/cards/{pan}", first).then().body("status", equalTo("INACTIVE"));
        given().spec(Specs.CARDS).when().get("/api/cards/{pan}", second).then().body("status", equalTo("INACTIVE"));
    }

    static Stream<Arguments> invalidBulkUpdates() {
        String pan = TestData.panWithBin(TestData.BIN);
        return Stream.of(
                Arguments.of(Map.of("status", "BLOCKED"),
                        "IllegalArgumentException", "Either bin or pans must be provided"),
                Arguments.of(Map.of("bins", List.of("400000"), "pans", List.of(pan), "status", "BLOCKED"),
                        "IllegalArgumentException", "Only one of bin or pans must be provided"),
                Arguments.of(Map.of("pans", List.of(pan)),
                        "MethodArgumentNotValidException", "must not be null")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 {2}")
    @MethodSource("invalidBulkUpdates")
    @DisplayName("400: bulk-update требует ровно один из списков bins/pans и статус (CardServiceImpl.bulkUpdateStatus)")
    void bulkUpdateRejectsInvalidRequest(Map<String, Object> body, String error, String message) {
        // given
        var request = given().spec(Specs.GATEWAY).body(body);

        // when
        var response = request.when().post("/api/cards/bulk-update");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo(error))
                .body("message", equalTo(message))
                .body("serviceName", equalTo("card-management"));
    }
}
