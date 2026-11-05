package com.processing.cardmanagement.services.retries;

import com.processing.cardmanagement.exceptions.OutOfRetriesException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RetryServiceImplTest {

    private final RetryServiceImpl retryService = new RetryServiceImpl();

    @Test
    void shouldReturnResultWhenSupplierSucceedsImmediately() {
        // Arrange + Act
        var result = retryService.supply(3, () -> "ok");

        // Assert
        assertThat(result).isEqualTo("ok");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRetryAndReturnResultWhenSupplierFailsOnce() {
        // Arrange
        Supplier<String> supplier = mock(Supplier.class);
        when(supplier.get())
            .thenThrow(new IllegalStateException("first attempt fails"))
            .thenReturn("ok");

        // Act
        var result = retryService.supply(3, supplier);

        // Assert
        assertThat(result).isEqualTo("ok");
        verify(supplier, times(2)).get();
    }

    @Test
    void shouldThrowOutOfRetriesWhenAllAttemptsFail() {
        // Arrange
        var calls = new AtomicInteger();

        // Act + Assert
        assertThatThrownBy(() -> retryService.supply(2, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("always fails");
        }))
            .isInstanceOf(OutOfRetriesException.class)
            .extracting(ex -> ((OutOfRetriesException) ex).getReason())
            .isInstanceOf(IllegalStateException.class);
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test
    void shouldCallSupplierOnceWhenMaxRetriesIsZero() {
        // Arrange
        var calls = new AtomicInteger();

        // Act + Assert
        assertThatThrownBy(() -> retryService.supply(0, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("fails");
        })).isInstanceOf(OutOfRetriesException.class);
        assertThat(calls.get()).isEqualTo(1);
    }
}
