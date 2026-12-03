package com.processing.apitests.transactions;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/**
 * Валидация POST /api/transactions на Gateway. Правила и тексты — TransactionRequestValidator,
 * формат ошибки — openapi.yaml (ErrorResponse, пример VALIDATION_ERROR).
 * Один невалидный класс — один запрос: остальные поля валидны.
 */
@DisplayName("Transactions: валидация запроса на Gateway")
class TransactionValidationApiTest extends BaseApiTest {

    private static AuthRequestBuilder validRequest() {
        return AuthRequestBuilder.purchase(TestData.panWithBin(TestData.BIN));
    }

    private static void assertGatewayValidationError(io.restassured.response.Response response, String message) {
        response.then()
                .statusCode(400)
                .contentType(ContentType.JSON)
                .body("error", equalTo("VALIDATION_ERROR"))
                .body("message", equalTo(message))
                .body("serviceName", equalTo("gateway"))
                .body("timestamp", notNullValue())
                .body("retryAfterMs", nullValue());
    }

    @ParameterizedTest(name = "без поля {0} -> \"Field ''{0}'' is required\"")
    @ValueSource(strings = {"mti", "stan", "pan", "processingCode", "currencyCode", "transmissionDateTime",
            "terminalId", "merchantId", "mcc", "acquirerId", "amount"})
    @DisplayName("400: каждое обязательное поле AuthorizationRequest (api-spec.md, колонка «Обязательное»)")
    void missingRequiredField(String field) {
        // given
        var body = validRequest().without(field).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field '" + field + "' is required");
    }

    @ParameterizedTest(name = "{0} из пробелов -> required")
    @ValueSource(strings = {"mti", "stan", "pan", "processingCode", "currencyCode", "terminalId",
            "merchantId", "mcc", "acquirerId"})
    @DisplayName("400: строка из пробелов приравнена к отсутствию (requireValue: isBlank)")
    void blankFieldIsMissing(String field) {
        // given
        var body = validRequest().with(field, "   ").build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field '" + field + "' is required");
    }

    @ParameterizedTest(name = "mti={0}")
    @ValueSource(strings = {"0200", "0110", "100"})
    @DisplayName("400: mti допускает только 0100 (Auth Request)")
    void mtiMustBe0100(String mti) {
        // given
        var body = validRequest().with("mti", mti).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field 'mti' must be '0100'");
    }

    @ParameterizedTest(name = "pan={0}")
    @ValueSource(strings = {"400000123456789", "40000012345678901", "400000123456789A", "4000 0012345678"})
    @DisplayName("400: PAN ровно 16 цифр — границы 15/17 и нецифровые символы")
    void panMustBe16Digits(String pan) {
        // given
        var body = validRequest().with("pan", pan).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field 'pan' must be exactly 16 digits");
    }

    @ParameterizedTest(name = "amount={0}")
    @ValueSource(strings = {"0", "-1", "-0.01"})
    @DisplayName("400: amount > 0 — граница 0 и отрицательные значения")
    void amountMustBePositive(String amount) {
        // given
        var body = validRequest().with("amount", new BigDecimal(amount)).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field 'amount' must be > 0");
    }

    @ParameterizedTest(name = "currencyCode={0}")
    @ValueSource(strings = {"64", "6430"})
    @DisplayName("400: currencyCode ровно 3 символа — границы 2/4")
    void currencyCodeMustHave3Chars(String currencyCode) {
        // given
        var body = validRequest().with("currencyCode", currencyCode).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field 'currencyCode' must be exactly 3 characters");
    }

    @ParameterizedTest(name = "mcc={0}")
    @ValueSource(strings = {"541", "54111", "54A1"})
    @DisplayName("400: mcc ровно 4 цифры — границы 3/5 и буква")
    void mccMustBe4Digits(String mcc) {
        // given
        var body = validRequest().with("mcc", mcc).build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Field 'mcc' must be exactly 4 digits");
    }

    @ParameterizedTest(name = "тело: {0}")
    @ValueSource(strings = {"{", "[]", "{\"amount\": \"abc\"}", "{\"transmissionDateTime\": \"yesterday\"}"})
    @DisplayName("400: тело не разбирается как AuthorizationRequest")
    void unparsableBody(String rawBody) {
        // given
        var request = given().spec(Specs.GATEWAY).body(rawBody);

        // when
        var response = request.when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Request body must be valid JSON");
    }

    @Test
    @DisplayName("400: JSON null вместо объекта")
    void nullBody() {
        // given
        var request = given().spec(Specs.GATEWAY).body("null");

        // when
        var response = request.when().post("/api/transactions");

        // then
        assertGatewayValidationError(response, "Request body is required");
    }

    @Test
    @DisplayName("200: минимально допустимые значения — amount = 1, необязательный terminalType не передан")
    void minimalValidRequestPasses() {
        // given
        String pan = CardFactory.activeCard(10_000);
        var body = AuthRequestBuilder.purchase(pan).amount(1).without("terminalType").build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"));
    }

    @Test
    @KnownDefect("D3")
    @DisplayName("[D3] stan не из 6 цифр отклоняется Gateway с 400 (api-spec.md: stan String(6))")
    void stanFormatIsValidated() {
        // given
        String pan = CardFactory.activeCard(10_000);
        var body = AuthRequestBuilder.purchase(pan).with("stan", "12345").build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("VALIDATION_ERROR"))
                .body("message", containsString("stan"));
    }

    @Test
    @KnownDefect("D4")
    @DisplayName("[D4] currencyCode из букв отклоняется (api-spec.md: \"643\", ISO 4217 numeric)")
    void currencyCodeMustBeNumeric() {
        // given
        String pan = CardFactory.activeCard(10_000);
        var body = AuthRequestBuilder.purchase(pan).with("currencyCode", "ABC").build();

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("VALIDATION_ERROR"))
                .body("message", containsString("currencyCode"));
    }
}
