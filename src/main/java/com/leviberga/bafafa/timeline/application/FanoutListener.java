package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.graph.UserFollowed;
import com.leviberga.bafafa.graph.UserUnfollowed;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.post.PostCreated;
import com.leviberga.bafafa.post.PostReposted;
import com.leviberga.bafafa.post.PostView;
import com.leviberga.bafafa.timeline.application.FeedStore.FeedItem;
import com.leviberga.bafafa.timeline.application.TimelineProperties.Strategy;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Fan-out na escrita. Falhas do Redis propagam para o outbox tentar de novo; reentregas s?o inofensivas
 * porque ZADD ? idempotente. Roda por ?ltimo para n?o atrasar os demais consumidores.
 */
@Component
@RequiredArgsConstructor
@Order(Ordered.LOWEST_PRECEDENCE)
class FanoutListener {

    private static final int FOLLOWER_BATCH = 1000;
    private static final int BACKFILL = 50;

    private final TimelineProperties properties;
    private final GraphApi graph;
    private final PostApi posts;
    private final FeedStore store;
    private final MeterRegistry meters;

    @EventListener
    void on(PostCreated event) {
        if (enabled()) {
            fanout("post", event.authorId(), new FeedItem(event.postId(), event.createdAt().toEpochMilli()));
        }
    }

    @EventListener
    void on(PostReposted event) {
        if (enabled()) {
            Instant createdAt = event.createdAt() != null
                    ? event.createdAt()
                    : new ObjectId(event.repostId()).getDate().toInstant();
            fanout("repost", event.userId(), new FeedItem(event.repostId(), createdAt.toEpochMilli()));
        }
    }

    @EventListener
    void on(UserFollowed event) {
        // Um unfollow pode ter acontecido antes da entrega.
        if (!enabled() || !graph.followedAmong(event.followerId(), List.of(event.followeeId()))
                .contains(event.followeeId())) {
            return;
        }
        meters.timer("bafafa.timeline.fanout", "kind", "follow").record(() -> {
            if (isCelebrity(event.followeeId())) {
                recipients("follow").record(0);
                return;
            }
            List<FeedItem> items = posts.findFeedCandidates(List.of(event.followeeId()), null, BACKFILL).stream()
                    .map(FanoutListener::item)
                    .toList();
            // O backfill ? parcial: abaixo do item mais antigo dele a leitura precisa consultar o banco.
            store.add(List.of(event.followerId()), items,
                    items.size() < BACKFILL ? 0 : items.getLast().score());
            recipients("follow").record(1);
        });
    }

    @EventListener
    void on(UserUnfollowed event) {
        if (enabled()) {
            store.delete(event.followerId());
        }
    }

    private void fanout(String kind, String authorId, FeedItem item) {
        meters.timer("bafafa.timeline.fanout", "kind", kind).record(() -> {
            store.add(List.of(authorId), List.of(item));
            long total = 1;
            if (!isCelebrity(authorId)) {
                String cursor = null;
                do {
                    GraphApi.FollowerPage page = graph.followerIds(authorId, cursor, FOLLOWER_BATCH);
                    store.add(page.ids(), List.of(item));
                    total += page.ids().size();
                    cursor = page.nextCursor();
                } while (cursor != null);
            }
            recipients(kind).record(total);
        });
    }

    private boolean enabled() {
        return properties.strategy() != Strategy.PULL;
    }

    private boolean isCelebrity(String accountId) {
        return properties.strategy() == Strategy.HYBRID
                && graph.followerCount(accountId) > properties.celebrityThreshold();
    }

    private DistributionSummary recipients(String kind) {
        return meters.summary("bafafa.timeline.fanout.recipients", "kind", kind);
    }

    static FeedItem item(PostView post) {
        return new FeedItem(post.id(), post.createdAt().toEpochMilli());
    }
}
