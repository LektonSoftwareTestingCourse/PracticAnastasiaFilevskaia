package com.processing.apitests.support;

/**
 * Адреса сервисов поднятого стека. Значения по умолчанию совпадают с портами из .env.example,
 * переопределяются через -Dapi.*.url=...
 */
public final class ApiConfig {

    public static final String GATEWAY = prop("api.gateway.url", "http://localhost:8080");
    public static final String CARDS = prop("api.cards.url", "http://localhost:8081");
    public static final String SWITCH = prop("api.switch.url", "http://localhost:8082");
    public static final String AUTHORIZATION = prop("api.authorization.url", "http://localhost:8083");
    public static final String MERCHANT = prop("api.merchant.url", "http://localhost:8084");
    public static final String TERMINAL = prop("api.terminal.url", "http://localhost:8085");
    public static final String LOGGER = prop("api.logger.url", "http://localhost:8088");

    private ApiConfig() {
    }

    private static String prop(String key, String defaultValue) {
        return System.getProperty(key, defaultValue);
    }
}
