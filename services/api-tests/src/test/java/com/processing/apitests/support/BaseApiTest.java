package com.processing.apitests.support;

import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeAll;

import java.time.Duration;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;

/**
 * Общая точка готовности: тесты стартуют только когда Gateway видит все downstream-сервисы
 * (GET /health = 200), а симуляторы отвечают на /health. Это убирает ручной шаг «подождать стек».
 */
public abstract class BaseApiTest {

    private static volatile boolean stackReady;

    @BeforeAll
    static void waitForStack() {
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
        if (stackReady) {
            return;
        }
        // Холодный старт 11 контейнеров в CI занимает 1–2 минуты; 3 минуты — верхняя граница,
        // опрос раз в 3 с не создаёт лишней нагрузки на стартующие сервисы.
        await("стек СМП готов")
                .atMost(Duration.ofMinutes(3))
                .pollInterval(Duration.ofSeconds(3))
                .ignoreExceptions()
                .untilAsserted(() -> {
                    given().spec(Specs.GATEWAY).when().get("/health").then().statusCode(200);
                    given().spec(Specs.TERMINAL).when().get("/health").then().statusCode(200);
                    given().spec(Specs.MERCHANT).when().get("/health").then().statusCode(200);
                });
        stackReady = true;
    }
}
