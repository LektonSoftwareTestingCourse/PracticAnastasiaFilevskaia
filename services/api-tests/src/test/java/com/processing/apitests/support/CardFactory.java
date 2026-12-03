package com.processing.apitests.support;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

/**
 * Подготовка карт только через API, с явно заданным начальным состоянием:
 * баланс, дневной и месячный лимит задаются при создании, статус — через PATCH.
 */
public final class CardFactory {

    /** Лимиты «с запасом», чтобы не влиять на тесты, которые лимиты не проверяют. */
    public static final long BIG_DAILY_LIMIT = 50_000_000L;
    public static final long BIG_MONTHLY_LIMIT = 500_000_000L;

    private CardFactory() {
    }

    public static Map<String, Object> createBody(long balance, long dailyLimit, long monthlyLimit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bin", TestData.BIN);
        body.put("cardholderName", TestData.cardholderName());
        body.put("currencyCode", "643");
        body.put("dailyLimit", BigDecimal.valueOf(dailyLimit));
        body.put("monthlyLimit", BigDecimal.valueOf(monthlyLimit));
        body.put("initialBalance", BigDecimal.valueOf(balance));
        return body;
    }

    /** Создаёт ACTIVE-карту через Gateway и возвращает её PAN. */
    public static String activeCard(long balance, long dailyLimit, long monthlyLimit) {
        return given()
                .spec(Specs.GATEWAY)
                .body(createBody(balance, dailyLimit, monthlyLimit))
                .when()
                .post("/api/cards")
                .then()
                .statusCode(201)
                .body("status", equalTo("ACTIVE"))
                .extract()
                .path("pan");
    }

    public static String activeCard(long balance) {
        return activeCard(balance, BIG_DAILY_LIMIT, BIG_MONTHLY_LIMIT);
    }

    /** Меняет состояние карты через PATCH /api/cards/{pan} (openapi.yaml). */
    public static void patch(String pan, Map<String, Object> changes) {
        given()
                .spec(Specs.GATEWAY)
                .body(changes)
                .when()
                .patch("/api/cards/{pan}", pan)
                .then()
                .statusCode(200);
    }

    public static void setStatus(String pan, String status) {
        patch(pan, Map.of("status", status));
    }

    /**
     * Баланс читается у владельца данных (Card Management) напрямую, минуя кеш Gateway
     * (кеш может отдавать устаревшее значение — дефект D5 в отчёте).
     */
    public static BigDecimal balance(String pan) {
        Object value = given()
                .spec(Specs.CARDS)
                .when()
                .get("/api/cards/{pan}", pan)
                .then()
                .statusCode(200)
                .extract()
                .path("availableBalance");
        return Money.of(value);
    }

    public static String expiryDate(String pan) {
        return given()
                .spec(Specs.CARDS)
                .when()
                .get("/api/cards/{pan}", pan)
                .then()
                .statusCode(200)
                .extract()
                .path("expiryDate");
    }
}
