package com.leviberga.bafafa.engagement.application;

import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.engagement.domain.Like;
import com.leviberga.bafafa.engagement.domain.LikeRepository;
import com.leviberga.bafafa.engagement.domain.PostStats;
import com.leviberga.bafafa.post.PostApi;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReconciliationIntegrationTest {

    @Autowired
    MongoTemplate mongo;

    @Autowired
    LikeRepository likes;

    @Autowired
    PostApi posts;

    @Autowired
    Clock clock;

    @Test
    void dryRunDetectsWithoutChanging() {
        String postId = tamperedStats(Duration.ofHours(1));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ReconciliationJob job = job(true, meters);

        job.run();
        job.run();

        assertEquals(42, stats(postId).getLikeCount());
        assertEquals(2, meters.counter("bafafa.reconciliation.diverged").count());
        assertEquals(0, meters.counter("bafafa.reconciliation.fixed").count());
    }

    @Test
    void fixesOnlyAfterTwoConsecutiveRuns() {
        String postId = tamperedStats(Duration.ofHours(1));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ReconciliationJob job = job(false, meters);

        job.run();
        assertEquals(42, stats(postId).getLikeCount());

        job.run();
        assertEquals(1, stats(postId).getLikeCount());
        assertEquals(0, stats(postId).getRepostCount());
        assertEquals(1, meters.counter("bafafa.reconciliation.fixed").count());
    }

    @Test
    void ignoresRecentlyChangedStats() {
        String postId = tamperedStats(Duration.ofSeconds(5));
        ReconciliationJob job = job(false, new SimpleMeterRegistry());

        job.run();
        job.run();

        assertEquals(42, stats(postId).getLikeCount());
    }

    /** Uma curtida real e um contador adulterado direto no Mongo. */
    private String tamperedStats(Duration age) {
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), PostStats.class);
        String postId = new ObjectId().toHexString();
        likes.insert(Like.of(postId, "fan", clock.instant()));
        // Como nos ajustes reais, o _id hexadecimal é gravado como ObjectId.
        mongo.insert(new Document("_id", new ObjectId(postId))
                .append("likeCount", 42L)
                .append("updatedAt", Date.from(Instant.now().minus(age))), "post_stats");
        return postId;
    }

    private PostStats stats(String postId) {
        return mongo.findById(postId, PostStats.class);
    }

    private ReconciliationJob job(boolean dryRun, SimpleMeterRegistry meters) {
        return new ReconciliationJob(mongo, likes, posts,
                new ReconciliationProperties(dryRun, Duration.ofMinutes(10), 1), meters, clock);
    }
}
