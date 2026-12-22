package com.leviberga.bafafa.ratelimit.infra;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class LoadtestRateLimitTest {
    @Test
    void loadtestCannotStartWithProduction() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("loadtest", "prod");
        assertThrows(IllegalStateException.class,
                () -> new RedisRateLimiter(mock(StringRedisTemplate.class), new SimpleMeterRegistry(), environment));
    }
}
