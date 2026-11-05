package com.processing.service;

import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.transactionlogger.TransactionRequest;
import com.processing.common.dto.transactionlogger.TransactionStatus;
import com.processing.config.SwitchProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Фабричные методы (Object Mother) для тестов Switch: типовые настройки, запросы и ответы.
 */
public final class SwitchTestData {

    public static final String PAN = "4000001234567890";
    public static final String STAN = "000001";
    public static final String RRN = "123456789012";
    public static final Instant TRANSMISSION_TIME = Instant.parse("2026-06-05T18:12:49Z");

    private SwitchTestData() {
    }

    /** Настройки с маленькими таймаутами и задержкой retry 1 мс, чтобы тесты были быстрыми. */
    public static SwitchProperties properties() {
        return new SwitchProperties(
                "1.0.0-test",
                Map.of("400000", "ISS001", "400001", "ISS002", "400004", "ISS005"),
                "http://authorization",
                "http://logger",
                "http://merchant-acquirer",
                new SwitchProperties.HttpProperties(1000, 1000, 1000),
                new SwitchProperties.RetryProperties(3, List.of(1L, 1L, 1L)),
                new SwitchProperties.CircuitBreakerSection(
                        new SwitchProperties.CircuitBreakerProperties(50, 4, 2, 30_000L)));
    }

    public static AuthorizationRequest request() {
        return requestWithPan(PAN);
    }

    public static AuthorizationRequest requestWithPan(String pan) {
        return AuthorizationRequest.builder()
                .mti("0100")
                .stan(STAN)
                .pan(pan)
                .processingCode("000000")
                .amount(new BigDecimal("1000"))
                .currencyCode("643")
                .transmissionDateTime(TRANSMISSION_TIME)
                .terminalId("TERM0001")
                .terminalType("POS")
                .merchantId("MERCH0000000002")
                .mcc("5045")
                .acquirerId("ACQ002")
                .issuerId(null)
                .build();
    }

    public static AuthorizationResponse approvedResponse() {
        return new AuthorizationResponse(
                "0110", STAN, RRN, "AUTH01", "00", "APPROVED", null, 15);
    }

    public static AuthorizationResponse declinedResponse() {
        return new AuthorizationResponse(
                "0110", STAN, null, null, "05", "DECLINED", "CARD_BLOCKED", 12);
    }

    public static TransactionRequest transaction() {
        return new TransactionRequest(
                UUID.randomUUID(), "0100", STAN, RRN, PAN, "000000",
                new BigDecimal("1000"), "643", "TERM0001", "POS", "MERCH0000000002",
                "5045", "ACQ002", "ISS001", new BigDecimal("2.50"),
                TransactionStatus.APPROVED, null, "AUTH01", 15,
                TRANSMISSION_TIME, Instant.parse("2026-06-05T18:12:50Z"));
    }
}
