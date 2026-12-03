package com.processing.apitests.support;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Билдер тела POST /api/internal/log (api-spec.md §7, модель Transaction; TransactionRequest в common).
 */
public final class TransactionLogBuilder {

    private final Map<String, Object> body = new LinkedHashMap<>();

    private TransactionLogBuilder() {
        body.put("id", TestData.uuid());
        body.put("mti", "0100");
        body.put("stan", TestData.stan());
        body.put("rrn", TestData.rrn());
        body.put("pan", TestData.loggerOnlyPan());
        body.put("processingCode", "000000");
        body.put("amount", BigDecimal.valueOf(15000));
        body.put("currencyCode", "643");
        body.put("terminalId", TestData.terminalId());
        body.put("terminalType", "POS");
        body.put("merchantId", TestData.merchantId());
        body.put("mcc", "5411");
        body.put("acquirerId", "ACQ001");
        body.put("issuerId", TestData.BIN_ISSUER);
        body.put("status", "APPROVED");
        body.put("authCode", "A1B2C3");
        body.put("processingTimeMs", 42);
        body.put("transmissionDateTime", TestData.now());
        body.put("createdAt", TestData.now());
    }

    public static TransactionLogBuilder approved() {
        return new TransactionLogBuilder();
    }

    public TransactionLogBuilder with(String field, Object value) {
        body.put(field, value);
        return this;
    }

    public String id() {
        return (String) body.get("id");
    }

    public String pan() {
        return (String) body.get("pan");
    }

    public String stan() {
        return (String) body.get("stan");
    }

    public Map<String, Object> build() {
        return new LinkedHashMap<>(body);
    }
}
