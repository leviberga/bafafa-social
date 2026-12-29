package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.timeline.application.TimelineProperties.Strategy;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class TimelineConfig {

    @Bean
    FeedCandidateSource feedCandidateSource(TimelineProperties properties, GraphApi graph, PostApi posts,
                                            FeedStore store, FeedRebuilder rebuilder, MeterRegistry meters) {
        PullSource pull = new PullSource(graph, posts);
        return properties.strategy() == Strategy.PULL
                ? pull
                : new PushSource(pull, properties, graph, posts, store, rebuilder, meters);
    }
}
