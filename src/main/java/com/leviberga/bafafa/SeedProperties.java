package com.leviberga.bafafa;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;
import java.time.Instant;

@ConfigurationProperties("bafafa.seed")
public record SeedProperties(
        @DefaultValue("5000") int users,
        @DefaultValue("20") int postsPerUser,
        @DefaultValue("42") long randomSeed,
        @DefaultValue("false") boolean reset,
        String password,
        Instant referenceTime,
        @DefaultValue("loadtest/data/users.json") Path output) {
    public SeedProperties {
        if (users < 11 || users > 100_000 || postsPerUser < 1 || postsPerUser > 1000) {
            throw new IllegalArgumentException("Seed requer 11 a 100000 usuários e 1 a 1000 posts por usuário");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Configure bafafa.seed.password");
        }
    }
}
