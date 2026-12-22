package com.leviberga.bafafa.ratelimit.infra;

import com.leviberga.bafafa.ratelimit.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("bafafa.loadtest.rate-limit")
public record LoadtestRateLimitProperties(int capacity, Duration period) {
    RateLimitPolicy policy() {
        return new RateLimitPolicy(capacity, period);
    }
}
