package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.timeline.application.TimelineProperties.Strategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Só para medições: popula os feeds das contas do dataset antes da carga, para medir o regime estável. */
@Slf4j
@Component
@Profile("loadtest")
@ConditionalOnProperty("bafafa.timeline.prewarm-file")
class FeedPrewarmer implements ApplicationRunner {

    private final TimelineProperties properties;
    private final FeedRebuilder rebuilder;
    private final JsonMapper json;
    private final Path file;

    FeedPrewarmer(TimelineProperties properties, FeedRebuilder rebuilder, JsonMapper json,
                  @Value("${bafafa.timeline.prewarm-file}") Path file) {
        this.properties = properties;
        this.rebuilder = rebuilder;
        this.json = json;
        this.file = file;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (properties.strategy() == Strategy.PULL) {
            return;
        }
        List<Callable<Void>> tasks = new ArrayList<>();
        for (JsonNode user : json.readTree(Files.readAllBytes(file))) {
            String accountId = user.required("accountId").asString();
            tasks.add(() -> {
                rebuilder.rebuild(accountId);
                return null;
            });
        }
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (Future<Void> result : executor.invokeAll(tasks)) {
                result.get();
            }
        }
        log.info("Pré-aquecimento concluído: {} feeds", tasks.size());
    }
}
