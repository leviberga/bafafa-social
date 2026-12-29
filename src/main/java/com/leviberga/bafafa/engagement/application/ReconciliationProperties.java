package com.leviberga.bafafa.engagement.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "bafafa.reconciliation")
public record ReconciliationProperties(
        @DefaultValue("true") boolean dryRun,
        @DefaultValue("10m") Duration quietPeriod,
        @DefaultValue("500") int batchSize) {
}
