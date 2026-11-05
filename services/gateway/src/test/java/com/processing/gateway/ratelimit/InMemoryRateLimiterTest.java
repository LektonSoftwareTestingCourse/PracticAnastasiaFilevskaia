package com.processing.gateway.ratelimit;

import com.github.benmanes.caffeine.cache.Ticker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryRateLimiterTest {

    private static final String KEY = "10.0.0.1";

    private final AtomicLong nanos = new AtomicLong();
    private final Ticker ticker = nanos::get;

    private InMemoryRateLimiter limiter;

    @BeforeEach
    void setUp() {
        // 2 токена в корзине, пополнение 1 токен в секунду
        limiter = InMemoryRateLimiter.forTesting(2, 1.0, Duration.ofMinutes(10), 100, ticker);
    }

    @Test
    void shouldAllowRequestsUpToCapacity() {
        // Arrange + Act
        var first = limiter.allowRequest(KEY);
        var second = limiter.allowRequest(KEY);

        // Assert
        assertThat(first).isTrue();
        assertThat(second).isTrue();
    }

    @Test
    void shouldRejectRequestWhenBucketIsEmpty() {
        // Arrange
        limiter.allowRequest(KEY);
        limiter.allowRequest(KEY);

        // Act
        var result = limiter.allowRequest(KEY);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void shouldAllowRequestAgainWhenTokenRefilled() {
        // Arrange
        limiter.allowRequest(KEY);
        limiter.allowRequest(KEY);
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(1));

        // Act
        var result = limiter.allowRequest(KEY);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void shouldNotRefillAboveCapacity() {
        // Arrange
        limiter.allowRequest(KEY);
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(100));
        limiter.allowRequest(KEY);
        limiter.allowRequest(KEY);

        // Act
        var result = limiter.allowRequest(KEY);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void shouldKeepSeparateBucketsForDifferentKeys() {
        // Arrange
        limiter.allowRequest(KEY);
        limiter.allowRequest(KEY);

        // Act
        var otherClient = limiter.allowRequest("10.0.0.2");

        // Assert
        assertThat(otherClient).isTrue();
    }

    @Test
    void shouldRejectEverythingWhenCapacityIsZero() {
        // Arrange
        var zero = InMemoryRateLimiter.forTesting(0, 1.0, Duration.ofMinutes(10), 100, ticker);

        // Act
        var result = zero.allowRequest(KEY);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void shouldCreateFreshBucketWhenOldOneExpired() {
        // Arrange
        limiter.allowRequest(KEY);
        limiter.allowRequest(KEY);
        nanos.addAndGet(Duration.ofMinutes(11).toNanos());
        limiter.cleanUp();

        // Act
        var result = limiter.allowRequest(KEY);

        // Assert
        assertThat(result).isTrue();
    }
}
