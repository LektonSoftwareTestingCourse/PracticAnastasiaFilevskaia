package com.processing.authorization.services;

import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.RollbackRequest;
import com.processing.common.dto.cardmanagement.CardModel;
import com.processing.common.dto.cardmanagement.CardModelStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Фабричные методы (Object Mother) для тестов Authorization.
 */
public final class AuthTestData {

    public static final String PAN = "4000001234567890";
    public static final String BIN = "400000";
    public static final String ISSUER_ID = "ISS001";
    public static final String RRN = "123456789012";
    public static final BigDecimal AMOUNT = new BigDecimal("1000");
    public static final BigDecimal DAILY_LIMIT = new BigDecimal("100000");
    public static final BigDecimal MONTHLY_LIMIT = new BigDecimal("500000");
    public static final BigDecimal BALANCE = new BigDecimal("10000");

    /** Время запроса должно быть близко к «сейчас»: ответ считает длительность через Instant.now(). */
    public static final Instant REQUEST_TIME = Instant.now();

    /** Время операции фиксировано, чтобы проверки срока карты не зависели от даты запуска. */
    public static final Instant TRANSMISSION_TIME = Instant.parse("2026-06-15T12:00:00Z");

    private AuthTestData() {
    }

    public static AuthorizationRequest validRequest() {
        return requestAt(TRANSMISSION_TIME);
    }

    public static AuthorizationRequest requestAt(Instant transmissionTime) {
        return AuthorizationRequest.builder()
                .mti("0100")
                .stan("000001")
                .pan(PAN)
                .processingCode("000000")
                .amount(AMOUNT)
                .currencyCode("643")
                .transmissionDateTime(transmissionTime)
                .terminalId("TERM0001")
                .terminalType("POS")
                .merchantId("MERCH0000000002")
                .mcc("5045")
                .acquirerId("ACQ002")
                .issuerId(ISSUER_ID)
                .build();
    }

    public static CardModel activeCard() {
        return card(CardModelStatus.ACTIVE, YearMonth.of(2027, 12), BALANCE);
    }

    public static CardModel cardWithStatus(CardModelStatus status) {
        return card(status, YearMonth.of(2027, 12), BALANCE);
    }

    public static CardModel cardWithExpiry(YearMonth expiry) {
        return card(CardModelStatus.ACTIVE, expiry, BALANCE);
    }

    public static CardModel cardWithBalance(BigDecimal balance) {
        return card(CardModelStatus.ACTIVE, YearMonth.of(2027, 12), balance);
    }

    private static CardModel card(CardModelStatus status, YearMonth expiry, BigDecimal balance) {
        return new CardModel(
                UUID.randomUUID(), PAN, BIN, "IVAN IVANOV", expiry, status, "643",
                DAILY_LIMIT, MONTHLY_LIMIT, balance, ISSUER_ID, Instant.parse("2026-01-01T00:00:00Z"));
    }

    public static RollbackRequest rollbackRequest() {
        return new RollbackRequest(RRN, PAN, AMOUNT);
    }
}
