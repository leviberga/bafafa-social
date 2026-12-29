package com.leviberga.bafafa.identity.infra;

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class ManagementSecurityConfig {
    @Bean
    @Order(0)
    SecurityFilterChain managementSecurityFilterChain(HttpSecurity http, Environment environment) throws Exception {
        return http.securityMatcher(request -> {
                    Integer port = environment.getProperty("local.management.port", Integer.class);
                    Integer applicationPort = environment.getProperty("local.server.port", Integer.class);
                    return port != null && !port.equals(applicationPort) && request.getLocalPort() == port;
                })
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "prometheus", "outbox")).permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
