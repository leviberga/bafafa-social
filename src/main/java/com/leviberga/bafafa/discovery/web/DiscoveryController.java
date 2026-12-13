package com.leviberga.bafafa.discovery.web;

import com.leviberga.bafafa.discovery.application.Discovery;
import com.leviberga.bafafa.discovery.application.DiscoveryRateLimits;
import com.leviberga.bafafa.discovery.application.DiscoveryService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/discovery")
@RequiredArgsConstructor
class DiscoveryController {

    private final DiscoveryService discovery;
    private final DiscoveryRateLimits rateLimits;

    @GetMapping("/people")
    Discovery.Page people(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String q,
                          @RequestParam(defaultValue = "10") int limit, HttpServletRequest request) {
        UUID viewer = jwt == null ? null : UUID.fromString(jwt.getSubject());
        rateLimits.acquire(viewer, request.getRemoteAddr());
        return discovery.people(q, viewer, limit);
    }

    @GetMapping("/suggestions")
    Discovery.Page suggestions(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "5") int limit,
                               HttpServletRequest request) {
        UUID viewer = UUID.fromString(jwt.getSubject());
        rateLimits.acquire(viewer, request.getRemoteAddr());
        return discovery.suggestions(viewer, limit);
    }
}
