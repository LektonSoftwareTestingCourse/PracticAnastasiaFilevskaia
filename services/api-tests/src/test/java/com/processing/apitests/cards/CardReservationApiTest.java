package com.processing.apitests.cards;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.CardFactory;
import com.processing.apitests.support.KnownDefect;
import com.processing.apitests.support.Money;
import com.processing.apitests.support.Specs;
import com.processing.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * Внутренние эндпоинты Card Management из цепочки авторизации: reserve вызывает Authorization
 * при одобрении, rollback — Switch через Authorization. Вызываются напрямую (порт 8081).
 */
@DisplayName("Card Management (internal): reserve / rollback")
class CardReservationApiTest extends BaseApiTest {

    private static Map<String, Object> reserve(long amount, String rrn) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", BigDecimal.valueOf(amount));
        body.put("rrn", rrn);
        return body;
    }

    private static Map<String, Object> rollback(String pan, long amount, String rrn) {
        Map<String, Object> body = reserve(amount, rrn);
        body.put("pan", pan);
        return body;
    }

    @Test
    @DisplayName("200: reserve уменьшает доступный баланс на сумму")
    void reserveDebitsBalance() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given().spec(Specs.CARDS).body(reserve(3_000, TestData.rrn()))
                .when().post("/api/cards/{pan}/reserve", pan);

        // then
        response.then().statusCode(200).body("pan", equalTo(pan)).body("availableBalance", Money.eq(7_000));
    }

    @Test
    @DisplayName("200 на границе amount = баланс (остаток 0); 402 при amount = баланс + 1 (практика 2, TC-CMS-BV-11, EC-20)")
    void reserveBalanceBoundary() {
        // given
        String exact = CardFactory.activeCard(5_000);
        String over = CardFactory.activeCard(5_000);

        // when
        var onBoundary = given().spec(Specs.CARDS).body(reserve(5_000, TestData.rrn()))
                .when().post("/api/cards/{pan}/reserve", exact);
        var overBoundary = given().spec(Specs.CARDS).body(reserve(5_001, TestData.rrn()))
                .when().post("/api/cards/{pan}/reserve", over);

        // then
        onBoundary.then().statusCode(200).body("availableBalance", Money.eq(0));
        overBoundary.then()
                .statusCode(402)
                .body("error", equalTo("InsufficientFundsException"))
                .body("message", equalTo("Not enough funds on this account"))
                .body("serviceName", equalTo("card-management"));
        assertThat(CardFactory.balance(over), comparesEqualTo(BigDecimal.valueOf(5_000)));
    }

    @ParameterizedTest(name = "повтор с тем же RRN и amount={0} -> 409, списано один раз")
    @ValueSource(longs = {3_000, 5_000})
    @DisplayName("409: повторная доставка reserve с тем же RRN — и с теми же, и с другими данными (уникальный индекс rrn+pan)")
    void reserveIsIdempotentByRrn(long repeatedAmount) {
        // given
        String pan = CardFactory.activeCard(10_000);
        String rrn = TestData.rrn();
        given().spec(Specs.CARDS).body(reserve(3_000, rrn)).when().post("/api/cards/{pan}/reserve", pan)
                .then().statusCode(200);

        // when
        var repeated = given().spec(Specs.CARDS).body(reserve(repeatedAmount, rrn))
                .when().post("/api/cards/{pan}/reserve", pan);

        // then
        repeated.then()
                .statusCode(409)
                .body("error", equalTo("ReservationAlreadyExistsException"))
                .body("message", containsString("already exists in the database"));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(7_000)));
    }

    @Test
    @DisplayName("200: тот же RRN на другой карте — другой ключ, резерв проходит (миграция V5.6: индекс rrn+pan)")
    void sameRrnOnAnotherCardIsAccepted() {
        // given
        String first = CardFactory.activeCard(10_000);
        String second = CardFactory.activeCard(10_000);
        String rrn = TestData.rrn();
        given().spec(Specs.CARDS).body(reserve(1_000, rrn)).when().post("/api/cards/{pan}/reserve", first)
                .then().statusCode(200);

        // when
        var response = given().spec(Specs.CARDS).body(reserve(1_000, rrn))
                .when().post("/api/cards/{pan}/reserve", second);

        // then
        response.then().statusCode(200).body("availableBalance", Money.eq(9_000));
    }

    @Test
    @DisplayName("409: reserve по неактивной карте (Card.checkStatusOrThrow)")
    void reserveOnBlockedCard() {
        // given
        String pan = CardFactory.activeCard(10_000);
        CardFactory.setStatus(pan, "BLOCKED");

        // when
        var response = given().spec(Specs.CARDS).body(reserve(1_000, TestData.rrn()))
                .when().post("/api/cards/{pan}/reserve", pan);

        // then
        response.then()
                .statusCode(409)
                .body("error", equalTo("IllegalStateException"))
                .body("message", equalTo("Can't perform operation: card status is \"BLOCKED\""));
    }

    @Test
    @DisplayName("404: reserve по несуществующей карте")
    void reserveOnUnknownCard() {
        // given
        String pan = TestData.panWithBin(TestData.BIN);

        // when
        var response = given().spec(Specs.CARDS).body(reserve(1_000, TestData.rrn()))
                .when().post("/api/cards/{pan}/reserve", pan);

        // then
        response.then().statusCode(404).body("error", equalTo("CardNotFoundException"));
    }

    static Stream<Arguments> invalidReserveBodies() {
        Map<String, Object> noRrn = new HashMap<>();
        noRrn.put("amount", BigDecimal.valueOf(100));
        return Stream.of(
                Arguments.of(reserve(100, "12345678901"), "RRN number must contain exactly 12 digits"),
                Arguments.of(reserve(100, "1234567890123"), "RRN number must contain exactly 12 digits"),
                Arguments.of(reserve(0, TestData.rrn()), "must be greater than 0"),
                Arguments.of(noRrn, "must not be blank")
        );
    }

    @ParameterizedTest(name = "{0} -> 400 \"{1}\"")
    @MethodSource("invalidReserveBodies")
    @DisplayName("400: RRN ровно 12 цифр (11/13 — границы), amount > 0, rrn обязателен (ReserveRequest)")
    void reserveRejectsInvalidBody(Map<String, Object> body, String message) {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given().spec(Specs.CARDS).body(body).when().post("/api/cards/{pan}/reserve", pan);

        // then
        response.then()
                .statusCode(400)
                .body("error", equalTo("MethodArgumentNotValidException"))
                .body("message", equalTo(message));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(10_000)));
    }

    @Test
    @DisplayName("200 rollback возвращает средства; повторный rollback — 409, баланс не меняется")
    void rollbackRestoresBalanceOnce() {
        // given
        String pan = CardFactory.activeCard(10_000);
        String rrn = TestData.rrn();
        given().spec(Specs.CARDS).body(reserve(3_000, rrn)).when().post("/api/cards/{pan}/reserve", pan)
                .then().statusCode(200);

        // when
        var first = given().spec(Specs.CARDS).body(rollback(pan, 3_000, rrn))
                .when().post("/api/cards/{pan}/rollback", pan);
        var repeated = given().spec(Specs.CARDS).body(rollback(pan, 3_000, rrn))
                .when().post("/api/cards/{pan}/rollback", pan);

        // then
        first.then().statusCode(200).body("availableBalance", Money.eq(10_000));
        repeated.then()
                .statusCode(409)
                .body("error", equalTo("RollbackAlreadySatisfiedException"))
                .body("message", equalTo("Rollback with RRN \"" + rrn + "\" is already satisfied"));
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(10_000)));
    }

    @Test
    @DisplayName("404: rollback по RRN без резерва")
    void rollbackUnknownReservation() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given().spec(Specs.CARDS).body(rollback(pan, 100, TestData.rrn()))
                .when().post("/api/cards/{pan}/rollback", pan);

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("ReservationNotFoundException"))
                .body("message", containsString("Can not find reservation"));
    }

    @Test
    @KnownDefect("D6")
    @DisplayName("[D6] rollback с суммой, отличной от резерва, отклоняется (ключ RRN совпал, данные расходятся)")
    void rollbackWithDifferentAmountIsRejected() {
        // given
        String pan = CardFactory.activeCard(10_000);
        String rrn = TestData.rrn();
        given().spec(Specs.CARDS).body(reserve(3_000, rrn)).when().post("/api/cards/{pan}/reserve", pan)
                .then().statusCode(200);

        // when
        var response = given().spec(Specs.CARDS).body(rollback(pan, 9_000, rrn))
                .when().post("/api/cards/{pan}/rollback", pan);

        // then — иначе на карту зачисляется 9000 при резерве 3000
        response.then().statusCode(409);
        assertThat(CardFactory.balance(pan), comparesEqualTo(BigDecimal.valueOf(7_000)));
    }
}
