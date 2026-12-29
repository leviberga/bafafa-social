package com.leviberga.bafafa.timeline.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("bafafa.timeline")
public record TimelineProperties(
        @DefaultValue("pull") Strategy strategy,
        @DefaultValue("1000") long celebrityThreshold) {

    public enum Strategy {
        PULL, PUSH, HYBRID;

        public String tag() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }
}
