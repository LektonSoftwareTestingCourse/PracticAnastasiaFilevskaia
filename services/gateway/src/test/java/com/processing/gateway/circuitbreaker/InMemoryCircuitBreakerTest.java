package com.processing.gateway.circuitbreaker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryCircuitBreakerTest {

    private static final String SERVICE = "authorization";
    private static final Duration OPEN_DURATION = Duration.ofSeconds(10);
    private static final int THRESHOLD = 3;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-06-15T12:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    private InMemoryCircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        breaker = InMemoryCircuitBreaker.forTesting(OPEN_DURATION, THRESHOLD, clock);
    }

    private void failTimes(int times) {
        IntStream.range(0, times).forEach(i -> breaker.recordFailure(SERVICE));
    }

    private void advance(Duration duration) {
        now.set(now.get().plus(duration));
    }

    @Test
    void shouldAllowRequestsWhenClosed() {
        // Arrange + Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void shouldStayClosedWhenFailuresBelowThreshold() {
        // Arrange
        failTimes(THRESHOLD - 1);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void shouldOpenWhenFailuresReachThreshold() {
        // Arrange
        failTimes(THRESHOLD);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void shouldAllowSingleProbeWhenOpenDurationPassed() {
        // Arrange
        failTimes(THRESHOLD);
        advance(OPEN_DURATION);

        // Act
        var probe = breaker.allowRequest(SERVICE);
        var secondRequest = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(probe).isTrue();
        assertThat(secondRequest).isFalse();
    }

    @Test
    void shouldCloseWhenProbeSucceeds() {
        // Arrange
        failTimes(THRESHOLD);
        advance(OPEN_DURATION);
        breaker.allowRequest(SERVICE);
        breaker.recordSuccess(SERVICE);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void shouldReopenWhenProbeFails() {
        // Arrange
        failTimes(THRESHOLD);
        advance(OPEN_DURATION);
        breaker.allowRequest(SERVICE);
        breaker.recordFailure(SERVICE);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void shouldAllowNewProbeWhenPreviousOneReleased() {
        // Arrange
        failTimes(THRESHOLD);
        advance(OPEN_DURATION);
        breaker.allowRequest(SERVICE);
        breaker.releaseRequest(SERVICE);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void shouldKeepStateIndependentPerService() {
        // Arrange
        failTimes(THRESHOLD);

        // Act
        var other = breaker.allowRequest("switch");

        // Assert
        assertThat(other).isTrue();
    }

    @Test
    void shouldResetFailureCounterWhenSuccessRecorded() {
        // Arrange
        failTimes(THRESHOLD - 1);
        breaker.recordSuccess(SERVICE);
        failTimes(THRESHOLD - 1);

        // Act
        var result = breaker.allowRequest(SERVICE);

        // Assert
        assertThat(result).isTrue();
    }
}
