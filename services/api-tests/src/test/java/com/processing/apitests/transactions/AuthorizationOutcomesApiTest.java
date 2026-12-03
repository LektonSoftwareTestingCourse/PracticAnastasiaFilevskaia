package com.processing.apitests.transactions;

import com.processing.apitests.support.AuthRequestBuilder;
import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;

/**
 * Исходы алгоритма авторизации через Gateway (AuthServiceImpl.authorize, DeclineOutcome; RoutingService в Switch).
 * Порядок проверок в коде: карта найдена → статус → срок → баланс → лимиты → резерв.
 * Классы и границы — из практики 2 (docs/practice-2/test-design.md, разделы 2.1, 3.1, 5.1–5.3).
 * Код и причина проверяются вместе: CARD_BLOCKED и CARD_INACTIVE имеют одинаковый код 05.
 */
@DisplayName("Transactions: бизнес-исходы авторизации")
class AuthorizationOutcomesApiTest extends BaseApiTest {

    private static final String RRN = "\\d{12}";
    private static final String AUTH_CODE = "[0-9A-Z]{6}";

    private static Response pay(Map<String, Object> body) {
        return given().spec(Specs.GATEWAY).body(body).when().post("/api/transactions");
    }

    private static void assertApproved(Response response) {
        response.then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"));
    }

    private static void assertDeclined(Response response, String code, String reason) {
        response.then()
                .statusCode(200)
                .body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo(code))
                .body("declineReason", equalTo(reason))
                .body("rrn", nullValue())
                .body("authCode", nullValue());
    }

    private static void assertBalance(String pan, long expected) {
        assertThat("баланс карты " + pan, CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(expected)));
    }

    /** expiryDate фактически приходит как yyyy-MM (дефект D2), по контракту — MMyy; принимаем оба. */
    private static YearMonth expiryOf(String pan) {
        String raw = CardFactory.expiryDate(pan);
        return raw.matches("\\d{4}-\\d{2}") ? YearMonth.parse(raw) : YearMonth.parse(raw, DateTimeFormatter.ofPattern("MMyy"));
    }

    @Test
    @DisplayName("APPROVED 00: rrn 12 цифр, authCode 6 символов A-Z0-9, declineReason = null, сумма зарезервирована (TC-AUTH-EC-01)")
    void approvedPurchase() {
        // given
        String pan = CardFactory.activeCard(100_000);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan).amount(15_000);

        // when
        Response response = pay(request.build());

        // then
        response.then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/authorization-response.json"))
                .body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00"))
                .body("stan", equalTo(request.stan()))
                .body("rrn", matchesPattern(RRN))
                .body("authCode", matchesPattern(AUTH_CODE))
                .body("$", hasKey("declineReason"))
                .body("declineReason", nullValue())
                .body("processingTimeMs", greaterThanOrEqualTo(0));
        assertBalance(pan, 85_000);
    }

    @ParameterizedTest(name = "B=1000000, amount={0} -> {1} {2}")
    @CsvSource({
            "999999,  APPROVED, 00, ,                   1",
            "1000000, APPROVED, 00, ,                   0",
            "1000001, DECLINED, 51, INSUFFICIENT_FUNDS, 1000000"
    })
    @DisplayName("Граница суммы и баланса B−1 / B / B+1 (TC-AUTH-BV-01…03), путь «через данные запроса»")
    void balanceBoundary(long amount, String status, String code, String reason, long balanceAfter) {
        // given
        String pan = CardFactory.activeCard(1_000_000);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(amount).build());

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo(status))
                .body("responseCode", equalTo(code))
                .body("declineReason", equalTo(reason));
        assertBalance(pan, balanceAfter);
    }

    @Test
    @DisplayName("51 INSUFFICIENT_FUNDS через состояние карты: баланс уменьшен PATCH до суммы ниже запроса")
    void insufficientFundsViaCardState() {
        // given
        String pan = CardFactory.activeCard(100_000);
        CardFactory.patch(pan, Map.of("availableBalance", BigDecimal.valueOf(500)));

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(1_000).build());

        // then
        assertDeclined(response, "51", "INSUFFICIENT_FUNDS");
        assertBalance(pan, 500);
    }

    @ParameterizedTest(name = "D=500000, amount={0} -> {1} {2}")
    @CsvSource({
            "499999, APPROVED, 00, ",
            "500000, APPROVED, 00, ",
            "500001, DECLINED, 61, EXCEEDS_AMOUNT_LIMIT"
    })
    @DisplayName("Граница дневного лимита D−1 / D / D+1 (TC-AUTH-BV-04…06), путь «через данные запроса»")
    void dailyLimitBoundary(long amount, String status, String code, String reason) {
        // given
        String pan = CardFactory.activeCard(2_000_000, 500_000, 5_000_000);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(amount).build());

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo(status))
                .body("responseCode", equalTo(code))
                .body("declineReason", equalTo(reason));
    }

    @Test
    @DisplayName("61 EXCEEDS_AMOUNT_LIMIT через состояние карты: дневной лимит снижен PATCH — лимит читается заново при каждой авторизации")
    void dailyLimitViaCardState() {
        // given
        String pan = CardFactory.activeCard(100_000);
        CardFactory.patch(pan, Map.of("dailyLimit", BigDecimal.valueOf(400)));

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(1_000).build());

        // then
        assertDeclined(response, "61", "EXCEEDS_AMOUNT_LIMIT");
        assertBalance(pan, 100_000);
    }

    @Test
    @DisplayName("Смена суток: лимит исчерпан в 23:59:59Z → 61, в 00:00:00Z следующих суток снова APPROVED (TC-AUTH-BV-13, 14)")
    void dailyLimitResetsAtMidnightUtc() {
        // given
        String pan = CardFactory.activeCard(100_000, 10_000, 1_000_000);
        LocalDate day = LocalDate.of(2025, 5, 14);
        String lastSecond = day.atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toString();
        String nextMidnight = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString();
        assertApproved(pay(AuthRequestBuilder.purchase(pan).amount(10_000).at(lastSecond).build()));

        // when
        Response sameDay = pay(AuthRequestBuilder.purchase(pan).amount(1).at(lastSecond).build());
        Response nextDay = pay(AuthRequestBuilder.purchase(pan).amount(10_000).at(nextMidnight).build());

        // then
        assertDeclined(sameDay, "61", "EXCEEDS_AMOUNT_LIMIT");
        assertApproved(nextDay);
    }

    @ParameterizedTest(name = "M=800000, день 1: 500000, день 2: {0} -> {1} {2}")
    @CsvSource({
            "299999, APPROVED, 00, ",
            "300000, APPROVED, 00, ",
            "300001, DECLINED, 61, EXCEEDS_AMOUNT_LIMIT"
    })
    @DisplayName("Граница накопленного месячного лимита M−1 / M / M+1 (TC-AUTH-BV-07…09)")
    void monthlyLimitBoundary(long secondAmount, String status, String code, String reason) {
        // given
        String pan = CardFactory.activeCard(2_000_000, 500_000, 800_000);
        assertApproved(pay(AuthRequestBuilder.purchase(pan).amount(500_000)
                .at(TestData.at(LocalDate.of(2025, 4, 10), 12)).build()));

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(secondAmount)
                .at(TestData.at(LocalDate.of(2025, 4, 11), 12)).build());

        // then
        response.then()
                .statusCode(200)
                .body("status", equalTo(status))
                .body("responseCode", equalTo(code))
                .body("declineReason", equalTo(reason));
    }

    @Test
    @DisplayName("Смена месяца: месячный лимит исчерпан → 61, с 1-го числа следующего месяца снова APPROVED (TC-AUTH-BV-15, 16)")
    void monthlyLimitResetsWithNewMonth() {
        // given
        String pan = CardFactory.activeCard(2_000_000, 800_000, 800_000);
        String lastDay = TestData.at(LocalDate.of(2025, 6, 30), 12);
        String firstOfNext = LocalDate.of(2025, 7, 1).atStartOfDay().toInstant(ZoneOffset.UTC).toString();
        assertApproved(pay(AuthRequestBuilder.purchase(pan).amount(800_000).at(lastDay).build()));

        // when
        Response sameMonth = pay(AuthRequestBuilder.purchase(pan).amount(1).at(lastDay).build());
        Response nextMonth = pay(AuthRequestBuilder.purchase(pan).amount(800_000).at(firstOfNext).build());

        // then
        assertDeclined(sameMonth, "61", "EXCEEDS_AMOUNT_LIMIT");
        assertApproved(nextMonth);
    }

    @ParameterizedTest(name = "статус {0} -> {1} {2}")
    @CsvSource({
            "BLOCKED,  05, CARD_BLOCKED",
            "INACTIVE, 05, CARD_INACTIVE",
            "EXPIRED,  54, CARD_EXPIRED"
    })
    @DisplayName("Статус карты не ACTIVE (TC-AUTH-EC-04…06); CARD_EXPIRED здесь — путь «через состояние карты»")
    void nonActiveCardStatus(String cardStatus, String code, String reason) {
        // given
        String pan = CardFactory.activeCard(100_000);
        CardFactory.setStatus(pan, cardStatus);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(1_000).build());

        // then
        assertDeclined(response, code, reason);
        assertBalance(pan, 100_000);
    }

    @Test
    @DisplayName("54 CARD_EXPIRED через данные запроса: карта ACTIVE, transmissionDateTime после конца месяца expiryDate (TC-AUTH-BV-10…12)")
    void expiryBoundaryViaRequestDate() {
        // given
        String pan = CardFactory.activeCard(100_000);
        LocalDate lastValidDay = expiryOf(pan).atEndOfMonth();
        String dayBefore = TestData.at(lastValidDay.minusDays(1), 12);
        String lastSecond = lastValidDay.atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toString();
        String firstExpired = lastValidDay.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString();

        // when
        Response offMinus = pay(AuthRequestBuilder.purchase(pan).amount(1_000).at(dayBefore).build());
        Response on = pay(AuthRequestBuilder.purchase(pan).amount(1_000).at(lastSecond).build());
        Response offPlus = pay(AuthRequestBuilder.purchase(pan).amount(1_000).at(firstExpired).build());

        // then
        assertApproved(offMinus);
        assertApproved(on);
        assertDeclined(offPlus, "54", "CARD_EXPIRED");
    }

    @Test
    @DisplayName("Приоритет статуса: BLOCKED и сумма > баланса и > лимита → CARD_BLOCKED, не 51/61 (TC-AUTH-MC-01)")
    void cardStatusIsCheckedFirst() {
        // given
        String pan = CardFactory.activeCard(5_000, 5_000, 5_000);
        CardFactory.setStatus(pan, "BLOCKED");

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(600_000).build());

        // then
        assertDeclined(response, "05", "CARD_BLOCKED");
    }

    @Test
    @DisplayName("Баланс проверяется раньше лимитов: сумма > баланса и > лимита → 51 (TC-AUTH-MC-02)")
    void balanceIsCheckedBeforeLimits() {
        // given
        String pan = CardFactory.activeCard(5_000, 5_000, 5_000);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(10_000).build());

        // then
        assertDeclined(response, "51", "INSUFFICIENT_FUNDS");
    }

    @Test
    @DisplayName("Отказ не оставляет следов: после 51 сумма = баланс одобряется, баланс 0 (TC-AUTH-MC-03)")
    void declineHasNoSideEffects() {
        // given
        String pan = CardFactory.activeCard(10_000, 10_000, 10_000);
        assertDeclined(pay(AuthRequestBuilder.purchase(pan).amount(10_001).build()), "51", "INSUFFICIENT_FUNDS");

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).amount(10_000).build());

        // then
        assertApproved(response);
        assertBalance(pan, 0);
    }

    @Test
    @DisplayName("14 CARD_NOT_FOUND, путь 1: BIN не маршрутизируется — отказ формирует Switch, Authorization не вызывается")
    void cardNotFoundByUnroutedBin() {
        // given
        String pan = TestData.panWithBin(TestData.UNROUTED_BIN);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan);

        // when
        Response response = pay(request.build());

        // then — ответ собирает AuthorizationResponse.unknownBin: mti 0110, processingTimeMs 0
        assertDeclined(response, "14", "CARD_NOT_FOUND");
        response.then().body("mti", equalTo("0110")).body("processingTimeMs", equalTo(0));
        // в журнале эмитент не определён: Switch не нашёл BIN в таблице маршрутизации
        awaitLogged(pan, request.stan());
        given().spec(Specs.GATEWAY).queryParam("pan", pan).when().get("/api/transactions/search")
                .then().body(String.format("transactions.find { it.stan == '%s' }.issuerId", request.stan()), nullValue());
    }

    @Test
    @DisplayName("14 CARD_NOT_FOUND, путь 2: BIN известен, PAN нет в Card Management — отказ формирует Authorization")
    void cardNotFoundByUnknownPan() {
        // given
        String pan = TestData.panWithBin(TestData.BIN);
        AuthRequestBuilder request = AuthRequestBuilder.purchase(pan);

        // when
        Response response = pay(request.build());

        // then — тот же код и причина, но эмитент уже проставлен Switch
        assertDeclined(response, "14", "CARD_NOT_FOUND");
        awaitLogged(pan, request.stan());
        given().spec(Specs.GATEWAY).queryParam("pan", pan).when().get("/api/transactions/search")
                .then().body(String.format("transactions.find { it.stan == '%s' }.issuerId", request.stan()),
                        equalTo(TestData.BIN_ISSUER));
    }

    @Test
    @DisplayName("14 CARD_NOT_FOUND, путь 3: карта удалена (состояние карты)")
    void cardNotFoundForDeletedCard() {
        // given
        String pan = CardFactory.activeCard(10_000);
        given().spec(Specs.GATEWAY).when().delete("/api/cards/{pan}", pan).then().statusCode(204);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).build());

        // then
        assertDeclined(response, "14", "CARD_NOT_FOUND");
    }

    @Test
    @KnownDefect("D1")
    @DisplayName("[D1] Ответ авторизации имеет mti 0110 (api-spec.md: AuthorizationResponse.mti = \"0110\")")
    void approvedResponseHasMti0110() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        Response response = pay(AuthRequestBuilder.purchase(pan).build());

        // then
        response.then().statusCode(200).body("status", equalTo("APPROVED")).body("mti", equalTo("0110"));
    }

    /** Запись появляется в журнале асинхронно (Switch → RabbitMQ → Logger). */
    private static void awaitLogged(String pan, String stan) {
        await("транзакция " + stan + " в журнале")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> given().spec(Specs.GATEWAY).queryParam("pan", pan)
                        .when().get("/api/transactions/search")
                        .then().statusCode(200)
                        .body(String.format("transactions.findAll { it.stan == '%s' }", stan), hasSize(1)));
    }
}
