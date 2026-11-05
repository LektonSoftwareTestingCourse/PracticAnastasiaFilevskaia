package com.processing.cardmanagement.models;

import com.processing.cardmanagement.services.TransactionRunner;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Object Mother: фабрики тестовых данных для Card Management.
 */
public final class CardTestData {

    public static final String PAN = "4000001234567890";
    public static final String OTHER_PAN = "4000009876543210";
    public static final String BIN = "400000";
    public static final String ISSUER_ID = "ISS001";
    public static final String RRN = "123456789012";
    public static final BigDecimal BALANCE = new BigDecimal("1000.00");
    public static final BigDecimal DAILY_LIMIT = new BigDecimal("500.00");
    public static final BigDecimal MONTHLY_LIMIT = new BigDecimal("5000.00");

    private CardTestData() {
    }

    public static Card cardWithStatus(CardStatus status) {
        return new Card(
            UUID.randomUUID(), PAN, BIN, "IVAN IVANOV", YearMonth.now().plusYears(3), status,
            "643", DAILY_LIMIT, MONTHLY_LIMIT, BALANCE, ISSUER_ID, Instant.now()
        );
    }

    public static Card activeCard() {
        return cardWithStatus(CardStatus.ACTIVE);
    }

    public static Card cardWithBalance(BigDecimal balance) {
        var card = activeCard();
        return card.withData(card.status(), card.dailyLimit(), card.monthlyLimit(), balance);
    }

    public static CardDraft draft() {
        return new CardDraft(BIN, "IVAN IVANOV", CardStatus.ACTIVE, "643", DAILY_LIMIT, MONTHLY_LIMIT, BALANCE);
    }

    public static Reservation reservation(BigDecimal amount) {
        return new Reservation(PAN, amount, RRN);
    }

    /** Выполняет операции сразу, без реальной транзакции. */
    public static TransactionRunner directRunner() {
        return new TransactionRunner() {
            @Override
            public void run(Runnable operation) {
                operation.run();
            }

            @Override
            public <T> T runSupplier(Supplier<T> operation) {
                return operation.get();
            }

            @Override
            public <T> T runSupplierWithNestedQuery(Function<TransactionRunner, T> supplier) {
                return supplier.apply(this);
            }
        };
    }
}
