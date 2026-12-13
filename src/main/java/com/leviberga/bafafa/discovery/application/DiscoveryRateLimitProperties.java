package com.leviberga.bafafa.discovery.application;

import com.leviberga.bafafa.ratelimit.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "bafafa.discovery.rate-limit")
public record DiscoveryRateLimitProperties(Limit perIp, Limit perUser) {

    public DiscoveryRateLimitProperties {
        perIp = perIp != null ? perIp : new Limit(60, Duration.ofMinutes(1));
        perUser = perUser != null ? perUser : new Limit(120, Duration.ofMinutes(1));
    }

    public record Limit(int capacity, Duration period) {
        public RateLimitPolicy toPolicy() {
            return new RateLimitPolicy(capacity, period);
        }
    }
}
