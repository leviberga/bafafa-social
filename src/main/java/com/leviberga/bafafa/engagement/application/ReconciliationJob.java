package com.leviberga.bafafa.engagement.application;

import com.leviberga.bafafa.engagement.domain.LikeRepository;
import com.leviberga.bafafa.engagement.domain.PostStats;
import com.leviberga.bafafa.post.PostApi;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rede de segurança dos contadores eventuais. Só olha contadores parados há {@code quietPeriod} e só age quando a
 * mesma diferença aparece em duas execuções seguidas, para não confundir evento em voo com erro.
 */
@Slf4j
@Component
@EnableConfigurationProperties(ReconciliationProperties.class)
class ReconciliationJob {

    private record Drift(long likes, long reposts) {
    }

    private final MongoTemplate mongo;
    private final LikeRepository likes;
    private final PostApi posts;
    private final ReconciliationProperties properties;
    private final Clock clock;
    private final Counter checked;
    private final Counter diverged;
    private final Counter fixed;
    private Map<String, Drift> previous = Map.of();

    ReconciliationJob(MongoTemplate mongo, LikeRepository likes, PostApi posts,
                      ReconciliationProperties properties, MeterRegistry meters, Clock clock) {
        this.mongo = mongo;
        this.likes = likes;
        this.posts = posts;
        this.properties = properties;
        this.clock = clock;
        this.checked = meters.counter("bafafa.reconciliation.checked");
        this.diverged = meters.counter("bafafa.reconciliation.diverged");
        this.fixed = meters.counter("bafafa.reconciliation.fixed");
    }

    @Scheduled(cron = "${bafafa.reconciliation.cron:-}")
    synchronized void run() {
        Instant cutoff = clock.instant().minus(properties.quietPeriod());
        Map<String, Drift> current = new HashMap<>();
        String last = null;
        List<PostStats> batch;
        do {
            Query query = new Query().with(Sort.by("_id")).limit(properties.batchSize());
            if (last != null) {
                query.addCriteria(Criteria.where("_id").gt(last));
            }
            batch = mongo.find(query, PostStats.class);
            for (PostStats stats : batch) {
                last = stats.getPostId();
                if (stats.getUpdatedAt() == null || stats.getUpdatedAt().isBefore(cutoff)) {
                    check(stats, current);
                }
            }
        } while (batch.size() == properties.batchSize());
        previous = current;
    }

    private void check(PostStats stats, Map<String, Drift> current) {
        String postId = stats.getPostId();
        long likeCount = likes.countByPostId(postId);
        long repostCount = posts.countReposts(postId);
        checked.increment();
        Drift drift = new Drift(likeCount - stats.getLikeCount(), repostCount - stats.getRepostCount());
        if (drift.likes() == 0 && drift.reposts() == 0) {
            return;
        }
        diverged.increment();
        log.warn("Reconciliação: post {} divergente (likes {} -> {}, reposts {} -> {}){}", postId,
                stats.getLikeCount(), likeCount, stats.getRepostCount(), repostCount,
                properties.dryRun() ? " [dry-run]" : "");
        if (properties.dryRun() || !drift.equals(previous.get(postId))) {
            current.put(postId, drift);
            return;
        }
        // Só grava se o contador ainda for o que foi lido; um ajuste concorrente vence.
        Query unchanged = Query.query(Criteria.where("_id").is(postId).andOperator(
                sameValue("likeCount", stats.getLikeCount()),
                sameValue("repostCount", stats.getRepostCount())));
        Update update = new Update().set("likeCount", likeCount).set("repostCount", repostCount)
                .set("updatedAt", clock.instant());
        if (mongo.updateFirst(unchanged, update, PostStats.class).getModifiedCount() > 0) {
            fixed.increment();
        }
    }

    private static Criteria sameValue(String field, long value) {
        // Campo ausente vale 0 no documento Java, mas não casa com is(0).
        return value != 0
                ? Criteria.where(field).is(value)
                : new Criteria().orOperator(Criteria.where(field).is(0L), Criteria.where(field).is(null));
    }
}
