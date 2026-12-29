package com.leviberga.bafafa.timeline.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class FeedPrewarmerTest {

    @TempDir
    Path dir;

    @Test
    void rebuildsEveryAccountOfTheDatasetExceptInPull() throws Exception {
        Path users = Files.writeString(dir.resolve("users.json"), "[{\"accountId\":\"a\"},{\"accountId\":\"b\"}]");
        FeedRebuilder rebuilder = mock(FeedRebuilder.class);

        run(TimelineProperties.Strategy.PULL, rebuilder, users);
        verifyNoInteractions(rebuilder);

        run(TimelineProperties.Strategy.PUSH, rebuilder, users);
        verify(rebuilder).rebuild("a");
        verify(rebuilder).rebuild("b");
    }

    private static void run(TimelineProperties.Strategy strategy, FeedRebuilder rebuilder, Path users)
            throws Exception {
        new FeedPrewarmer(new TimelineProperties(strategy, 1000), rebuilder, JsonMapper.builder().build(), users)
                .run(new DefaultApplicationArguments());
    }
}
