package com.processing.exception;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExceptionsTest {

    @Test
    void shouldIncludeStanAttemptsAndLastErrorInAuthorizationExceptionMessage() {
        // Act
        AuthorizationException exception = new AuthorizationException("000001", 3, "timeout");

        // Assert
        assertThat(exception.getStan()).isEqualTo("000001");
        assertThat(exception.getMessage())
                .isEqualTo("Authorization service unavailable for STAN=000001 after 3 attempts. "
                        + "Last error: timeout");
    }

    @Test
    void shouldUseUnknownWhenAuthorizationExceptionHasNoLastError() {
        // Act
        AuthorizationException exception = new AuthorizationException("000001", 3, null);

        // Assert
        assertThat(exception.getMessage()).endsWith("Last error: unknown");
    }

    @Test
    void shouldIncludeTransactionDetailsInLoggerExceptionMessage() {
        // Arrange
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");

        // Act
        LoggerException exception = new LoggerException("000001", id, 3);

        // Assert
        assertThat(exception.getStan()).isEqualTo("000001");
        assertThat(exception.getMessage()).contains("000001").contains(id.toString()).contains("3 attempts");
    }

    @Test
    void shouldIncludeBinInUnknownBinExceptionMessage() {
        // Act
        UnknownBinException exception = new UnknownBinException("400005");

        // Assert
        assertThat(exception.getMessage()).isEqualTo("Unknown BIN '400005'");
    }
}
