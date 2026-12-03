package com.processing.apitests.gateway;

import com.processing.apitests.support.ApiConfig;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;

@DisplayName("Gateway: маршрутизация, документация, rate-limit")
class GatewayRoutingApiTest extends BaseApiTest {

    @ParameterizedTest(name = "{0} отдаёт OpenAPI сервиса с путём {1}")
    @CsvSource({
            // маршрут документации, путь, который должен быть, внутренний путь, который должен быть скрыт
            "/switch-docs,   /api/transactions,              /api/internal/route",
            "/logger-docs,   /api/transactions/search,       /api/internal/log",
            "/cards-docs,    /api/cards/{pan},               -",
            "/terminal-docs, /api/simulator/terminal/run,    -",
            "/merchant-docs, /api/simulator/merchant/run,    -"
    })
    @DisplayName("Маршруты *-docs: OpenAPI переписан на адрес Gateway, /api/internal/* скрыты (application.yml, OpenApiGatewayFilterFactory)")
    void docsRoutesExposeRewrittenOpenApi(String route, String expectedPath, String hiddenPath) {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get(route);

        // then
        var then = response.then()
                .statusCode(200)
                .body("openapi", startsWith("3."))
                .body("servers[0].url", equalTo(ApiConfig.GATEWAY))
                .body("paths", hasKey(expectedPath));
        if (!"-".equals(hiddenPath)) {
            then.body("paths", not(hasKey(hiddenPath)));
        }
    }

    @Test
    @DisplayName("404 от самого Gateway для пути без маршрута")
    void unknownRouteIsRejectedByGateway() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/no-such-route");

        // then
        response.then()
                .statusCode(404)
                .body("status", equalTo(404))
                .body("path", equalTo("/api/no-such-route"));
    }

    @Test
    @DisplayName("GET /api/transactions проксируется в Logger: 404 принадлежит transaction-logger, не Gateway")
    void getOnTransactionsRootIsAnsweredByLogger() {
        // given — маршрут logger: Path=/api/transactions/** (совпадает и с корнем, кроме POST)
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/transactions");

        // then
        response.then()
                .statusCode(404)
                .body("error", equalTo("Not found"))
                .body("serviceName", equalTo("transaction-logger"));
    }

    @Test
    @DisplayName("429 при превышении лимита 100 запросов/с с одного IP; после Retry-After запросы снова принимаются (openapi.yaml, TransactionRateLimitFilter)")
    void rateLimitRejectsBurstAndRecovers() throws Exception {
        // given — уникальный клиентский IP изолирует bucket этого теста от остальных;
        // тело "{}" отклоняется валидацией Gateway, поэтому нагрузка не уходит в downstream
        String clientIp = "10.77." + TestData.digits(2) + "." + TestData.digits(2);
        int requests = 400;
        ExecutorService pool = Executors.newFixedThreadPool(32);

        // when
        List<Future<Response>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            futures.add(pool.submit(() -> given()
                    .spec(Specs.GATEWAY)
                    .header("X-Forwarded-For", clientIp)
                    .body("{}")
                    .post("/api/transactions")));
        }
        Response rejected = null;
        for (Future<Response> future : futures) {
            Response response = future.get();
            if (response.statusCode() == 429) {
                rejected = response;
            }
        }
        pool.shutdown();

        // then
        org.hamcrest.MatcherAssert.assertThat("хотя бы один запрос отклонён лимитом", rejected, notNullValue());
        rejected.then()
                .statusCode(429)
                .header("Retry-After", equalTo("1"))
                .body("error", equalTo("RATE_LIMIT_EXCEEDED"))
                .body("message", equalTo("Too many requests. Try again later."))
                .body("retryAfterMs", equalTo(1000));
        // Retry-After = 1 c, bucket пополняется 100 токенов/с: 3 с — с запасом, опрос раз в 300 мс
        await("bucket пополнился после Retry-After")
                .atMost(Duration.ofSeconds(3))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> given()
                        .spec(Specs.GATEWAY)
                        .header("X-Forwarded-For", clientIp)
                        .body("{}")
                        .when()
                        .post("/api/transactions")
                        .then()
                        .statusCode(400)
                        .body("error", equalTo("VALIDATION_ERROR")));
    }

    @Test
    @KnownDefect("D12")
    @DisplayName("[D12] GET /api/simulator/merchants доступен через Gateway (openapi.yaml) — маршрута нет")
    void merchantsListIsRoutedThroughGateway() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/api/simulator/merchants");

        // then
        response.then().statusCode(200);
    }

    @Test
    @KnownDefect("D14")
    @DisplayName("[D14] Внутренний POST /api/cards/{pan}/reserve не должен быть доступен извне (openapi.yaml, тег Internal)")
    void internalReserveIsNotExposedThroughGateway() {
        // given
        String pan = CardFactory.activeCard(10_000);

        // when
        var response = given()
                .spec(Specs.GATEWAY)
                .body(Map.of("amount", BigDecimal.valueOf(100), "rrn", TestData.rrn()))
                .when()
                .post("/api/cards/{pan}/reserve", pan);

        // then
        response.then().statusCode(404);
    }
}
