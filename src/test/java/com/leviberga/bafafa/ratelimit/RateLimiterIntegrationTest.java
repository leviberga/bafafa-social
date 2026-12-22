package com.leviberga.bafafa.ratelimit;

import com.leviberga.bafafa.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RateLimiterIntegrationTest {

    @Autowired
    RateLimiter limiter;
    @Autowired
    MeterRegistry meters;

    @Test
    void allowsUpToCapacityThenRejectsWithRetryAfter() {
        String key = "test:" + UUID.randomUUID();
        RateLimitPolicy policy = new RateLimitPolicy(3, Duration.ofSeconds(30));
        double before = meters.counter("bafafa.ratelimit.rejected", "action", "post.create").count();

        for (int i = 0; i < 3; i++) {
            limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy);
        }

        RateLimitExceededException ex =
                assertThrows(RateLimitExceededException.class, () -> limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy));
        assertFalse(ex.retryAfter().isZero() || ex.retryAfter().isNegative());
        org.junit.jupiter.api.Assertions.assertEquals(before + 1,
                meters.counter("bafafa.ratelimit.rejected", "action", "post.create").count());
    }

    @Test
    void keysAreIndependent() {
        RateLimitPolicy policy = new RateLimitPolicy(1, Duration.ofSeconds(30));
        String first = "test:" + UUID.randomUUID();
        String second = "test:" + UUID.randomUUID();

        limiter.acquire(RateLimiter.Action.POST_CREATE, first, policy);

        assertThrows(RateLimitExceededException.class, () -> limiter.acquire(RateLimiter.Action.POST_CREATE, first, policy));
        assertDoesNotThrow(() -> limiter.acquire(RateLimiter.Action.POST_CREATE, second, policy));
    }

    @Test
    void tokensAreRefilledOverTime() {
        String key = "test:" + UUID.randomUUID();
        RateLimitPolicy policy = new RateLimitPolicy(2, Duration.ofSeconds(1)); // 1 token a cada 500 ms

        limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy);
        limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy);
        assertThrows(RateLimitExceededException.class, () -> limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy));

        await().atMost(Duration.ofSeconds(3)).ignoreExceptions()
                .untilAsserted(() -> limiter.acquire(RateLimiter.Action.POST_CREATE, key, policy));
    }
}