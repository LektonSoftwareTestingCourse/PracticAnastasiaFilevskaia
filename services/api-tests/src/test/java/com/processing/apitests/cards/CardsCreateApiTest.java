package com.processing.apitests.cards;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.oneOf;

@DisplayName("Cards: POST /api/cards и POST /api/cards/generate")
class CardsCreateApiTest extends BaseApiTest {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Test
    @DisplayName("201: карта ACTIVE с PAN на заданном BIN и балансом = initialBalance (api-spec.md §2)")
    void createCardReturnsActiveCard() {
        // given
        Map<String, Object> body = CardFactory.createBody(100_000, 15_000, 300_000);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then()
                .statusCode(201)
                .body("id", matchesPattern(UUID_PATTERN))
                .body("pan", matchesPattern("400000\\d{10}"))
                .body("bin", equalTo("400000"))
                .body("cardholderName", equalTo(body.get("cardholderName")))
                .body("status", equalTo("ACTIVE"))
                .body("currencyCode", equalTo("643"))
                .body("dailyLimit", Money.eq(15_000))
                .body("monthlyLimit", Money.eq(300_000))
                .body("availableBalance", Money.eq(100_000))
                // issuerId — из таблицы bin_issuers (миграция V5.2): 400000 -> ISS001
                .body("issuerId", equalTo("ISS001"))
                .body("expiryDate", notNullValue())
                .body("createdAt", notNullValue());
    }

    @ParameterizedTest(name = "cardholderName \"{0}\" допустим")
    @ValueSource(strings = {"A", "ANNA-MARIA O'NEIL", "J. R. R. TOLKIEN"})
    @DisplayName("201: граничные допустимые имена держателя (regex ^[A-Z\\s\\-.']+$, CreateCardRequest)")
    void createCardAcceptsBoundaryNames(String name) {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 0, 0);
        body.put("cardholderName", name);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then — лимиты 0 тоже граница допустимого (@NotNegative)
        response.then()
                .statusCode(201)
                .body("cardholderName", equalTo(name))
                .body("dailyLimit", Money.eq(0));
    }

    static Stream<Arguments> invalidCardFields() {
        return Stream.of(
                Arguments.of("bin", "40000", "BIN number must contain exactly 6 digits"),
                Arguments.of("bin", "4000000", "BIN number must contain exactly 6 digits"),
                Arguments.of("bin", "40000A", "BIN number must contain exactly 6 digits"),
                Arguments.of("cardholderName", "ivan ivanov",
                        "Cardholder name can contain only uppercase letters, spaces, ', dots and -"),
                Arguments.of("cardholderName", "IVAN1",
                        "Cardholder name can contain only uppercase letters, spaces, ', dots and -"),
                Arguments.of("currencyCode", "64", "The length must be exactly 3 symbols"),
                Arguments.of("currencyCode", "6430", "The length must be exactly 3 symbols"),
                Arguments.of("currencyCode", "64A", "Value can contain digits only"),
                Arguments.of("dailyLimit", BigDecimal.valueOf(-1), "Value can not be negative"),
                Arguments.of("monthlyLimit", BigDecimal.valueOf(-1), "Value can not be negative")
        );
    }

    @ParameterizedTest(name = "{0} = {1} -> 400 \"{2}\"")
    @MethodSource("invalidCardFields")
    @DisplayName("400: каждое правило CreateCardRequest отдельно, ошибка от card-management")
    void createCardRejectsInvalidField(String field, Object value, String expectedMessage) {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 100, 1_000);
        body.put(field, value);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("MethodArgumentNotValidException"))
                .body("message", equalTo(expectedMessage))
                .body("serviceName", equalTo("card-management"));
    }

    @ParameterizedTest(name = "без поля {0} -> 400")
    @ValueSource(strings = {"bin", "cardholderName", "currencyCode"})
    @DisplayName("400: обязательные поля (@NotBlank)")
    void createCardRequiresField(String field) {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 100, 1_000);
        body.remove(field);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then()
                .statusCode(400)
                .body("message", equalTo("must not be blank"))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @DisplayName("404: BIN отсутствует в bin_issuers (BinIssuerServiceImpl; префикс дублируется — R-8 в отчёте)")
    void createCardWithUnknownBin() {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 100, 1_000);
        body.put("bin", "123456");

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("BinNotFoundException"))
                .body("message", equalTo("BIN not found: Unknown BIN: 123456"))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @KnownDefect("D10")
    @DisplayName("[D10] Отрицательный initialBalance должен отклоняться (баланс в минорных единицах не может быть < 0)")
    void createCardRejectsNegativeBalance() {
        // given
        Map<String, Object> body = CardFactory.createBody(-1, 100, 1_000);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then().statusCode(400);
    }

    @Test
    @KnownDefect("D11")
    @DisplayName("[D11] dailyLimit > monthlyLimit при создании отклоняется так же, как в PATCH (практика 3, TC3-07)")
    void createCardRejectsDailyAboveMonthly() {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 500_000, 100_000);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then()
                .statusCode(400)
                .body("message", equalTo("Daily limit can not be larger than monthly limit"));
    }

    @Test
    @KnownDefect("D8")
    @DisplayName("[D8] Тело ошибки валидации карты называет нарушенное поле")
    void cardValidationErrorNamesField() {
        // given
        Map<String, Object> body = CardFactory.createBody(1_000, 100, 1_000);
        body.put("monthlyLimit", BigDecimal.valueOf(-1));

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards");

        // then
        response.then().statusCode(400).body("message", containsString("monthlyLimit"));
    }

    @Test
    @DisplayName("201: generate распределяет карты по BIN, issuerId по таблице bin_issuers (api-spec.md §2)")
    void generateCards() {
        // given
        Map<String, Object> body = Map.of("count", 2, "bins", List.of("400001"));

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards/generate");

        // then — статусы генератора: ACTIVE 95% / INACTIVE 3% / BLOCKED остаток (CardGeneratorService)
        response.then()
                .statusCode(201)
                .body("generated", equalTo(2))
                .body("cards", hasSize(2))
                .body("cards.pan", everyItem(matchesPattern("400001\\d{10}")))
                .body("cards.issuerId", everyItem(equalTo("ISS002")))
                .body("cards.status", everyItem(oneOf("ACTIVE", "INACTIVE", "BLOCKED")));
    }

    static Stream<Arguments> invalidGenerateRequests() {
        return Stream.of(
                Arguments.of(Map.of("count", 0, "bins", List.of("400000")),
                        "MethodArgumentNotValidException", "must be greater than or equal to 1"),
                Arguments.of(Map.of("count", 1, "bins", List.of()),
                        "MethodArgumentNotValidException", "must not be empty"),
                Arguments.of(Map.of("count", 1, "bins", List.of("4000")),
                        "MethodArgumentNotValidException", "BIN number must contain exactly 6 digits"),
                // верхняя граница: app.card-generator.max-count = 10000
                Arguments.of(Map.of("count", 10_001, "bins", List.of("400000")),
                        "CardGenerationLimitException", "Count exceeds maximum value: 10000")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 {1}")
    @MethodSource("invalidGenerateRequests")
    @DisplayName("400: ограничения generate (count >= 1, <= 10000, bins не пуст, BIN 6 цифр)")
    void generateRejectsInvalidRequest(Map<String, Object> body, String error, String message) {
        // given
        var request = given().spec(Specs.GATEWAY).body(body);

        // when
        var response = request.when().post("/api/cards/generate");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo(error))
                .body("message", equalTo(message))
                .body("serviceName", equalTo("card-management"));
    }

    @Test
    @DisplayName("404: generate с неизвестным BIN")
    void generateWithUnknownBin() {
        // given
        Map<String, Object> body = Map.of("count", 1, "bins", List.of("123456"));

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/cards/generate");

        // then
        response.then()
                .statusCode(404)
                .body("message", equalTo("BIN not found: Unknown BIN: 123456"))
                .body("serviceName", equalTo("card-management"));
    }
}
