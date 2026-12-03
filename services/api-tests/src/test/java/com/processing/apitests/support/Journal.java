package com.processing.apitests.support;

import static io.restassured.RestAssured.given;

/**
 * Чтение журнала транзакций через публичный поиск Gateway (GET /api/transactions/search).
 */
public final class Journal {

    private Journal() {
    }

    /** Количество записей журнала по PAN — используется как условие ожидания Awaitility. */
    public static int countByPan(String pan) {
        Integer total = given()
                .spec(Specs.GATEWAY)
                .queryParam("pan", pan)
                .when()
                .get("/api/transactions/search")
                .then()
                .statusCode(200)
                .extract()
                .path("total");
        return total;
    }
}
