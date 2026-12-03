package com.processing.apitests.support;

import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.JsonConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.path.json.config.JsonPathConfig.NumberReturnType;
import io.restassured.specification.RequestSpecification;

/**
 * Базовые RequestSpecification: адрес сервиса и общие заголовки задаются здесь один раз.
 * GATEWAY — единственная внешняя точка входа; остальные — прямой доступ к внутренним
 * эндпоинтам цепочки авторизации и логирования (порты проброшены в docker-compose.yaml).
 */
public final class Specs {

    /** Дробные числа читаем как BigDecimal, чтобы денежные суммы не теряли точность. */
    private static final RestAssuredConfig CONFIG = RestAssuredConfig.config()
            .jsonConfig(JsonConfig.jsonConfig().numberReturnType(NumberReturnType.BIG_DECIMAL));

    public static final RequestSpecification GATEWAY = base(ApiConfig.GATEWAY);
    public static final RequestSpecification CARDS = base(ApiConfig.CARDS);
    public static final RequestSpecification SWITCH = base(ApiConfig.SWITCH);
    public static final RequestSpecification AUTHORIZATION = base(ApiConfig.AUTHORIZATION);
    public static final RequestSpecification LOGGER = base(ApiConfig.LOGGER);
    public static final RequestSpecification TERMINAL = base(ApiConfig.TERMINAL);
    public static final RequestSpecification MERCHANT = base(ApiConfig.MERCHANT);

    private Specs() {
    }

    private static RequestSpecification base(String baseUri) {
        return new RequestSpecBuilder()
                .setBaseUri(baseUri)
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .setConfig(CONFIG)
                .build();
    }
}
