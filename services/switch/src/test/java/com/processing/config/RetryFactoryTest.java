package com.processing.config;

import com.processing.service.SwitchTestData;
import io.github.resilience4j.retry.Retry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RetryFactoryTest {

    private static SwitchProperties propertiesWithBackoff(List<Long> backoffMs) {
        SwitchProperties base = SwitchTestData.properties();
        return new SwitchProperties(
                base.version(), base.binRouting(), base.authorizationUrl(), base.loggerUrl(),
                base.merchantAcquirerUrl(), base.http(),
                new SwitchProperties.RetryProperties(4, backoffMs), base.circuitBreaker());
    }

    @Test
    void shouldTakeMaxAttemptsFromPropertiesWhenCreatingRetry() {
        // Act
        Retry retry = RetryFactory.authorizationRetry(propertiesWithBackoff(List.of(10L)));

        // Assert
        assertThat(retry.getName()).isEqualTo("authorization");
        assertThat(retry.getRetryConfig().getMaxAttempts()).isEqualTo(4);
    }

    @Test
    void shouldNameRetryLoggerWhenCreatingLoggerRetry() {
        // Act
        Retry retry = RetryFactory.loggerRetry(propertiesWithBackoff(List.of(10L)));

        // Assert
        assertThat(retry.getName()).isEqualTo("logger");
    }

    @ParameterizedTest(name = "failedAttempts={0} -> {1} ms")
    @CsvSource({"1, 100", "2, 200", "3, 400", "4, 400", "0, 100"})
    void shouldPickBackoffByAttemptAndRepeatLastValueWhenAttemptsExceedList(
            int failedAttempts, long expectedMs) {
        // Arrange
        Retry retry = RetryFactory.authorizationRetry(propertiesWithBackoff(List.of(100L, 200L, 400L)));

        // Act
        long interval = retry.getRetryConfig().getIntervalFunction().apply(failedAttempts);

        // Assert
        assertThat(interval).isEqualTo(expectedMs);
    }

    @Test
    void shouldUseMinimalIntervalWhenBackoffIsNull() {
        // Arrange
        Retry retry = RetryFactory.authorizationRetry(propertiesWithBackoff(null));

        // Act
        long interval = retry.getRetryConfig().getIntervalFunction().apply(1);

        // Assert
        assertThat(interval).isEqualTo(1L);
    }

    @Test
    void shouldUseMinimalIntervalWhenBackoffIsEmpty() {
        // Arrange
        Retry retry = RetryFactory.authorizationRetry(propertiesWithBackoff(List.of()));

        // Act
        long interval = retry.getRetryConfig().getIntervalFunction().apply(2);

        // Assert
        assertThat(interval).isEqualTo(1L);
    }

    @Test
    void shouldNotAllowIntervalBelowMinimumWhenBackoffContainsZero() {
        // Arrange
        Retry retry = RetryFactory.authorizationRetry(propertiesWithBackoff(List.of(0L)));

        // Act
        long interval = retry.getRetryConfig().getIntervalFunction().apply(1);

        // Assert
        assertThat(interval).isEqualTo(1L);
    }
}
