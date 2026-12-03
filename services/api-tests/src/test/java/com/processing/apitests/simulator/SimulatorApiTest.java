package com.processing.apitests.simulator;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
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
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.oneOf;

/**
 * Симуляторы терминалов и мерчантов через Gateway (api-spec.md §4).
 * Объём прогона минимальный (count = 2): симуляторы тратят баланс случайных карт пула.
 */
@DisplayName("Simulator: terminal и merchant")
class SimulatorApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: terminal/run normal — totalSubmitted = count, каждый ответ APPROVED или DECLINED")
    void terminalRun() {
        // given — симулятору нужна хотя бы одна ACTIVE-карта в пуле
        CardFactory.activeCard(1_000_000);
        Map<String, Object> body = Map.of("count", 2, "scenario", "normal", "tps", 10);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/terminal/run");

        // then
        var result = response.then()
                .statusCode(200)
                .body("totalSubmitted", equalTo(2))
                .body("transactions", hasSize(2))
                .body("transactions.status", everyItem(oneOf("APPROVED", "DECLINED")))
                .body("elapsedMs", greaterThanOrEqualTo(0))
                .extract();
        int approved = result.path("approved");
        int declined = result.path("declined");
        assertThat("approved + declined = totalSubmitted", approved + declined, equalTo(2));
    }

    static Stream<Arguments> invalidTerminalRequests() {
        return Stream.of(
                Arguments.of(Map.of("count", 0, "scenario", "normal", "tps", 10), "Validation failed"),
                Arguments.of(Map.of("count", 2, "scenario", "normal", "tps", 0), "Validation failed"),
                Arguments.of(Map.of("count", 2, "scenario", "weekend", "tps", 10), "Invalid request format")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 {1}")
    @MethodSource("invalidTerminalRequests")
    @DisplayName("400: count >= 1, tps >= 1, scenario из enum (TerminalRunRequest); ошибка от terminal-simulator")
    void terminalRunRejectsInvalidRequest(Map<String, Object> body, String error) {
        // given
        var request = given().spec(Specs.GATEWAY).body(body);

        // when
        var response = request.when().post("/api/simulator/terminal/run");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo(error))
                .body("serviceName", equalTo("terminal-simulator"));
    }

    @Test
    @KnownDefect("D9")
    @DisplayName("[D9] Тело из спецификации {count, scenario} без tps принимается (api-spec.md §4)")
    void terminalRunAcceptsSpecBody() {
        // given
        CardFactory.activeCard(1_000_000);
        Map<String, Object> body = Map.of("count", 1, "scenario", "normal");

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/terminal/run");

        // then
        response.then().statusCode(200).body("totalSubmitted", equalTo(1));
    }

    @Test
    @DisplayName("Непрерывный режим: start 200, повторный start 422, stop 200 (TerminalSimulatorController, нет в api-spec.md)")
    void continuousModeLifecycle() {
        // given — сбрасываем возможный «хвост» прошлого прогона; stop идемпотентен
        CardFactory.activeCard(1_000_000);
        given().spec(Specs.GATEWAY).when().post("/api/simulator/terminal/stop").then().statusCode(200);
        Map<String, Object> body = Map.of("tps", 1, "transactionType", "NORMAL");

        try {
            // when
            var started = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/terminal/start-continuous");
            var startedAgain = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/terminal/start-continuous");

            // then
            started.then().statusCode(200);
            startedAgain.then()
                    .statusCode(422)
                    .body("error", equalTo("Illegal state"))
                    .body("message", equalTo("Continuous simulation is already running!"))
                    .body("serviceName", equalTo("terminal-simulator"));
        } finally {
            given().spec(Specs.GATEWAY).when().post("/api/simulator/terminal/stop").then().statusCode(200);
        }
    }

    @Test
    @DisplayName("400: start-continuous с tps = 0")
    void continuousModeRejectsZeroTps() {
        // given
        Map<String, Object> body = Map.of("tps", 0, "transactionType", "NORMAL");

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/terminal/start-continuous");

        // then
        response.then().statusCode(400).body("error", equalTo("Validation failed"));
    }

    @Test
    @DisplayName("200: merchant/run grocery с mcc 5411 — totalSubmitted = count (api-spec.md §4)")
    void merchantRun() {
        // given
        CardFactory.activeCard(1_000_000);
        Map<String, Object> body = Map.of("count", 2, "scenario", "grocery", "mccCodes", List.of("5411"), "tps", 10);

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/merchant/run");

        // then
        var result = response.then()
                .statusCode(200)
                .body("totalSubmitted", equalTo(2))
                .body("transactions.size()", lessThanOrEqualTo(2))
                .body("elapsedMs", greaterThanOrEqualTo(0))
                .extract();
        int approved = result.path("approved");
        int declined = result.path("declined");
        assertThat("approved + declined <= totalSubmitted", approved + declined, lessThanOrEqualTo(2));
    }

    static Stream<Arguments> invalidMerchantRequests() {
        return Stream.of(
                Arguments.of(Map.of("count", 0, "scenario", "grocery"), "count : must be greater than or equal to 1"),
                Arguments.of(Map.of("count", 1), "scenario : Scenario is required"),
                Arguments.of(Map.of("count", 1, "scenario", "grocery", "tps", 0), "tps : tps must be >= 1"),
                Arguments.of(Map.of("count", 1, "scenario", "casino"), "casino")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 \"{1}\"")
    @MethodSource("invalidMerchantRequests")
    @DisplayName("400: ограничения SimulatorRequest; ошибка от merchant-acquirer")
    void merchantRunRejectsInvalidRequest(Map<String, Object> body, String messagePart) {
        // given
        var request = given().spec(Specs.GATEWAY).body(body);

        // when
        var response = request.when().post("/api/simulator/merchant/run");

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("Invalid request"))
                .body("message", containsString(messagePart))
                .body("serviceName", equalTo("Merchant acquirer simulator"));
    }

    @Test
    @DisplayName("404: merchant/run с MCC, для которого нет мерчантов")
    void merchantRunWithUnknownMcc() {
        // given
        Map<String, Object> body = Map.of("count", 1, "scenario", "grocery", "mccCodes", List.of("0000"));

        // when
        var response = given().spec(Specs.GATEWAY).body(body).when().post("/api/simulator/merchant/run");

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("Resource not found"))
                .body("message", containsString("not found"))
                .body("serviceName", equalTo("Merchant acquirer simulator"));
    }

    @Test
    @DisplayName("400 / 404: внутренний merchant/fee (вызывается Switch) — обязательные поля и неизвестная транзакция")
    void merchantFeeErrors() {
        // given
        String stan = TestData.stan();
        Map<String, Object> unknown = Map.of(
                "transmissionDateTime", TestData.now(),
                "pan", TestData.panWithBin(TestData.BIN),
                "stan", stan,
                "terminalId", TestData.terminalId(),
                "amount", BigDecimal.valueOf(100));
        Map<String, Object> incomplete = Map.of("stan", stan);

        // when
        var notFound = given().spec(Specs.GATEWAY).body(unknown).when().post("/api/simulator/merchant/fee");
        var invalid = given().spec(Specs.GATEWAY).body(incomplete).when().post("/api/simulator/merchant/fee");

        // then
        notFound.then()
                .statusCode(404)
                .body("message", equalTo("Acquirer fee not found for stan = " + stan));
        invalid.then()
                .statusCode(400)
                .body("error", equalTo("Invalid request"))
                .body("message", containsString("pan"))
                .body("message", containsString("terminalId"))
                .body("message", containsString("transmissionDateTime"));
    }
}
