package com.processing.cardmanagement.models;

import com.processing.cardmanagement.exceptions.RollbackAlreadySatisfiedException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.processing.cardmanagement.models.CardTestData.PAN;
import static com.processing.cardmanagement.models.CardTestData.reservation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationTest {

    private static final BigDecimal AMOUNT = new BigDecimal("100.00");

    @Test
    void shouldStartWithReservedStatusWhenCreated() {
        // Arrange + Act
        var reservation = reservation(AMOUNT);

        // Assert
        assertThat(reservation.status()).isEqualTo(ReservationStatus.RESERVED);
    }

    @Test
    void shouldCreateRollbackLinkedToReservation() {
        // Arrange
        var reservation = reservation(AMOUNT);

        // Act
        var rollback = reservation.startRollback(AMOUNT);

        // Assert
        assertThat(rollback.reservationId()).isEqualTo(reservation.id());
        assertThat(rollback.pan()).isEqualTo(PAN);
        assertThat(rollback.rollbackAmount()).isEqualByComparingTo(AMOUNT);
    }

    @Test
    void shouldMarkRolledBackWhenRollbackApplied() {
        // Arrange
        var reservation = reservation(AMOUNT);
        var rollback = reservation.startRollback(AMOUNT);

        // Act
        var result = reservation.rolledBack(rollback);

        // Assert
        assertThat(result.status()).isEqualTo(ReservationStatus.ROLLED_BACK);
        assertThat(result.id()).isEqualTo(reservation.id());
    }

    @Test
    void shouldThrowWhenRollbackStartedTwice() {
        // Arrange
        var reservation = reservation(AMOUNT);
        var rolledBack = reservation.rolledBack(reservation.startRollback(AMOUNT));

        // Act + Assert
        assertThatThrownBy(() -> rolledBack.startRollback(AMOUNT))
            .isInstanceOf(RollbackAlreadySatisfiedException.class);
    }

    @Test
    void shouldThrowWhenRollbackBelongsToAnotherReservation() {
        // Arrange
        var reservation = reservation(AMOUNT);
        var foreignRollback = reservation(AMOUNT).startRollback(AMOUNT);

        // Act + Assert
        assertThatThrownBy(() -> reservation.rolledBack(foreignRollback))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
