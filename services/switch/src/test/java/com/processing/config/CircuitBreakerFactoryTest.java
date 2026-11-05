package com.processing.config;

import com.processing.service.SwitchTestData;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class CircuitBreakerFactoryTest {

    @Test
    void shouldApplyAuthorizationSettingsWhenCreatingCircuitBreaker() {
        // Act
        CircuitBreaker circuitBreaker =
                CircuitBreakerFactory.authorizationCircuitBreaker(SwitchTestData.properties());

        // Assert
        CircuitBreakerConfig config = circuitBreaker.getCircuitBreakerConfig();
        assertThat(circuitBreaker.getName()).isEqualTo("authorization");
        assertThat(config.getFailureRateThreshold()).isEqualTo(50f);
        assertThat(config.getSlidingWindowSize()).isEqualTo(4);
        assertThat(config.getMinimumNumberOfCalls()).isEqualTo(2);
        assertThat(config.getWaitIntervalFunctionInOpenState().apply(1))
                .isEqualTo(Duration.ofSeconds(30).toMillis());
    }

    @Test
    void shouldStartClosedAndOpenAfterFailuresExceedThreshold() {
        // Arrange
        CircuitBreaker circuitBreaker =
                CircuitBreakerFactory.authorizationCircuitBreaker(SwitchTestData.properties());
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        // Act
        circuitBreaker.onError(0, java.util.concurrent.TimeUnit.MILLISECONDS, new RuntimeException("fail"));
        circuitBreaker.onError(0, java.util.concurrent.TimeUnit.MILLISECONDS, new RuntimeException("fail"));

        // Assert
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }
}
