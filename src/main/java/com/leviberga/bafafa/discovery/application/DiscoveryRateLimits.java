package com.leviberga.bafafa.discovery.application;

import com.leviberga.bafafa.ratelimit.RateLimitPolicy;
import com.leviberga.bafafa.ratelimit.RateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@EnableConfigurationProperties(DiscoveryRateLimitProperties.class)
public class DiscoveryRateLimits {

    private final RateLimiter limiter;
    private final RateLimitPolicy perIp;
    private final RateLimitPolicy perUser;

    public DiscoveryRateLimits(RateLimiter limiter, DiscoveryRateLimitProperties properties) {
        this.limiter = limiter;
        this.perIp = properties.perIp().toPolicy();
        this.perUser = properties.perUser().toPolicy();
    }

    public void acquire(UUID viewerId, String ip) {
        if (viewerId == null) {
            limiter.acquire(RateLimiter.Action.DISCOVERY, "discovery:ip:" + ip, perIp);
        } else {
            limiter.acquire(RateLimiter.Action.DISCOVERY, "discovery:user:" + viewerId, perUser);
        }
    }
}
