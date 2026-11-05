package com.processing.cardmanagement.models;

import com.processing.cardmanagement.exceptions.InsufficientFundsException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.YearMonth;

import static com.processing.cardmanagement.models.CardTestData.ISSUER_ID;
import static com.processing.cardmanagement.models.CardTestData.OTHER_PAN;
import static com.processing.cardmanagement.models.CardTestData.PAN;
import static com.processing.cardmanagement.models.CardTestData.RRN;
import static com.processing.cardmanagement.models.CardTestData.activeCard;
import static com.processing.cardmanagement.models.CardTestData.cardWithBalance;
import static com.processing.cardmanagement.models.CardTestData.cardWithStatus;
import static com.processing.cardmanagement.models.CardTestData.draft;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardTest {

    @ParameterizedTest
    @CsvSource({"1000.00, 1000.00", "1000.00, 999.99", "1000.00, 0.01"})
    void shouldCreateReservationWhenBalanceIsEnough(String balance, String amount) {
        // Arrange
        var card = cardWithBalance(new BigDecimal(balance));

        // Act
        var reservation = card.startReservation(new BigDecimal(amount), RRN);

        // Assert
        assertThat(reservation.pan()).isEqualTo(PAN);
        assertThat(reservation.reservationAmount()).isEqualByComparingTo(amount);
        assertThat(reservation.status()).isEqualTo(ReservationStatus.RESERVED);
    }

    @Test
    void shouldThrowInsufficientFundsWhenAmountExceedsBalance() {
        // Arrange
        var card = cardWithBalance(new BigDecimal("100.00"));

        // Act + Assert
        assertThatThrownBy(() -> card.startReservation(new BigDecimal("100.01"), RRN))
            .isInstanceOf(InsufficientFundsException.class);
    }

    @ParameterizedTest
    @EnumSource(value = CardStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void shouldThrowIllegalStateWhenCardIsNotActive(CardStatus status) {
        // Arrange
        var card = cardWithStatus(status);

        // Act + Assert
        assertThatThrownBy(card::checkStatusOrThrow)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(status.name());
    }

    @Test
    void shouldNotThrowWhenCardIsActive() {
        // Arrange
        var card = activeCard();

        // Act + Assert
        assertThatCode(card::checkStatusOrThrow).doesNotThrowAnyException();
    }

    @Test
    void shouldDecreaseBalanceWhenReservationApplied() {
        // Arrange
        var card = cardWithBalance(new BigDecimal("1000.00"));
        var reservation = card.startReservation(new BigDecimal("250.00"), RRN);

        // Act
        var result = card.withReservation(reservation);

        // Assert
        assertThat(result.availableBalance()).isEqualByComparingTo("750.00");
        assertThat(result.id()).isEqualTo(card.id());
    }

    @Test
    void shouldThrowWhenReservationBelongsToAnotherCard() {
        // Arrange
        var card = activeCard();
        var foreign = new Reservation(OTHER_PAN, new BigDecimal("10.00"), RRN);

        // Act + Assert
        assertThatThrownBy(() -> card.withReservation(foreign))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldIncreaseBalanceWhenRollbackApplied() {
        // Arrange
        var card = cardWithBalance(new BigDecimal("750.00"));
        var reservation = new Reservation(PAN, new BigDecimal("250.00"), RRN);
        var rollback = reservation.startRollback(new BigDecimal("250.00"));

        // Act
        var result = card.withRollback(rollback);

        // Assert
        assertThat(result.availableBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void shouldThrowWhenRollbackBelongsToAnotherCard() {
        // Arrange
        var card = activeCard();
        var foreign = new Reservation(OTHER_PAN, BigDecimal.TEN, RRN).startRollback(BigDecimal.TEN);

        // Act + Assert
        assertThatThrownBy(() -> card.withRollback(foreign))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldSetDeletedStatusWhenCardDeleted() {
        // Arrange
        var card = activeCard();

        // Act
        var result = card.deleted();

        // Assert
        assertThat(result.status()).isEqualTo(CardStatus.DELETED);
    }

    @Test
    void shouldThrowWhenCardDeletedTwice() {
        // Arrange
        var card = cardWithStatus(CardStatus.DELETED);

        // Act + Assert
        assertThatThrownBy(card::deleted).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldReplaceFieldsWhenDataIsValid() {
        // Arrange
        var card = activeCard();

        // Act
        var result = card.withData(
            CardStatus.BLOCKED, new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("5")
        );

        // Assert
        assertThat(result.status()).isEqualTo(CardStatus.BLOCKED);
        assertThat(result.dailyLimit()).isEqualByComparingTo("10");
        assertThat(result.monthlyLimit()).isEqualByComparingTo("20");
        assertThat(result.availableBalance()).isEqualByComparingTo("5");
    }

    @ParameterizedTest
    @CsvSource({"-1, 10", "1, -10", "-1, -1"})
    void shouldThrowWhenLimitIsNegative(String daily, String monthly) {
        // Arrange
        var card = activeCard();

        // Act + Assert
        assertThatThrownBy(() -> card.withData(
            CardStatus.ACTIVE, new BigDecimal(daily), new BigDecimal(monthly), BigDecimal.ONE
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldThrowWhenDailyLimitExceedsMonthly() {
        // Arrange
        var card = activeCard();

        // Act + Assert
        assertThatThrownBy(() -> card.withData(
            CardStatus.ACTIVE, new BigDecimal("100"), new BigDecimal("99"), BigDecimal.ONE
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldCopyCardWithNewPanAndNewIdWhenCopyWithPan() {
        // Arrange
        var card = activeCard();

        // Act
        var copy = card.copyWithPan(OTHER_PAN);

        // Assert
        assertThat(copy.pan()).isEqualTo(OTHER_PAN);
        assertThat(copy.id()).isNotEqualTo(card.id());
        assertThat(copy.cardholderName()).isEqualTo(card.cardholderName());
    }

    @Test
    void shouldBuildCardFromDraft() {
        // Arrange
        var draft = draft();

        // Act
        var card = Card.fromDraft(PAN, ISSUER_ID, 3, draft);

        // Assert
        assertThat(card.pan()).isEqualTo(PAN);
        assertThat(card.issuerId()).isEqualTo(ISSUER_ID);
        assertThat(card.bin()).isEqualTo(draft.bin());
        assertThat(card.availableBalance()).isEqualByComparingTo(draft.initialBalance());
        assertThat(card.expiryDate()).isEqualTo(YearMonth.now().plusYears(3));
    }
}
