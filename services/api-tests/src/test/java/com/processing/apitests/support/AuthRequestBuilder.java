package com.processing.apitests.support;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Билдер тела AuthorizationRequest (api-spec.md, модель AuthorizationRequest).
 * По умолчанию — валидный запрос покупки на 1000 копеек с уникальными STAN, terminalId, merchantId.
 */
public final class AuthRequestBuilder {

    private final Map<String, Object> body = new LinkedHashMap<>();

    private AuthRequestBuilder(String pan) {
        body.put("mti", "0100");
        body.put("stan", TestData.stan());
        body.put("pan", pan);
        body.put("processingCode", "000000");
        body.put("amount", BigDecimal.valueOf(1000));
        body.put("currencyCode", "643");
        body.put("transmissionDateTime", TestData.now());
        body.put("terminalId", TestData.terminalId());
        body.put("terminalType", "POS");
        body.put("merchantId", TestData.merchantId());
        body.put("mcc", "5411");
        body.put("acquirerId", "ACQ001");
    }

    public static AuthRequestBuilder purchase(String pan) {
        return new AuthRequestBuilder(pan);
    }

    public AuthRequestBuilder amount(long amount) {
        body.put("amount", BigDecimal.valueOf(amount));
        return this;
    }

    public AuthRequestBuilder at(String isoInstant) {
        body.put("transmissionDateTime", isoInstant);
        return this;
    }

    public AuthRequestBuilder merchant(String merchantId) {
        body.put("merchantId", merchantId);
        return this;
    }

    public AuthRequestBuilder mcc(String mcc) {
        body.put("mcc", mcc);
        return this;
    }

    /** Для прямого вызова Authorization: issuerId обязателен (его проставляет Switch). */
    public AuthRequestBuilder issuer(String issuerId) {
        body.put("issuerId", issuerId);
        return this;
    }

    public AuthRequestBuilder with(String field, Object value) {
        body.put(field, value);
        return this;
    }

    public AuthRequestBuilder without(String field) {
        body.remove(field);
        return this;
    }

    public String stan() {
        return (String) body.get("stan");
    }

    public Map<String, Object> build() {
        return new LinkedHashMap<>(body);
    }
}
