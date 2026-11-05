package com.processing.gateway.shutdown;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GracefulShutdownStateTest {

    @Test
    void shouldNotBeShuttingDownByDefault() {
        // Arrange + Act
        var state = new GracefulShutdownState();

        // Assert
        assertThat(state.isShuttingDown()).isFalse();
    }

    @Test
    void shouldBeShuttingDownAfterStart() {
        // Arrange
        var state = new GracefulShutdownState();

        // Act
        state.startShutdown();

        // Assert
        assertThat(state.isShuttingDown()).isTrue();
    }
}
