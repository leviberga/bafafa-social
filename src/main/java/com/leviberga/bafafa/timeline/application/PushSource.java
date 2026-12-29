package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.post.PostView;
import com.leviberga.bafafa.timeline.application.FeedStore.FeedItem;
import com.leviberga.bafafa.timeline.application.TimelineProperties.Strategy;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lê o ZSET pré-calculado (e, em hybrid, mescla os posts de celebridades). Sempre que o ZSET não
 * garante a página inteira, a resposta vem do {@link PullSource}: nunca há feed vazio por cache frio.
 */
@Slf4j
@RequiredArgsConstructor
class PushSource implements FeedCandidateSource {

    private static final Comparator<PostView> NEWEST_FIRST = Comparator
            .<PostView>comparingLong(post -> post.createdAt().toEpochMilli())
            .thenComparing(PostView::id)
            .reversed();

    private final PullSource pull;
    private final TimelineProperties properties;
    private final GraphApi graph;
    private final PostApi posts;
    private final FeedStore store;
    private final FeedRebuilder rebuilder;
    private final MeterRegistry meters;

    @Override
    public String cursorFor(PostView last) {
        return FeedCursor.of(last).toString();
    }

    @Override
    public List<PostView> find(UUID viewerId, String cursor, int limit) {
        FeedCursor before = FeedCursor.parse(cursor);
        if (cursor != null && !cursor.isBlank() && before == null) {
            return pull.find(viewerId, cursor, limit);
        }
        String viewer = viewerId.toString();
        List<PostView> found = new ArrayList<>();
        try {
            Long floor = store.floor(viewer);
            if (floor == null) {
                return fallback("missing", viewerId, cursor, limit, true);
            }
            FeedCursor position = before;
            while (found.size() < limit) {
                List<FeedItem> batch = store.range(viewer, position, floor, limit);
                Map<String, PostView> visible = posts.findVisibleByIds(batch.stream().map(FeedItem::id).toList());
                batch.stream().map(item -> visible.get(item.id())).filter(post -> post != null)
                        .forEach(found::add);
                if (batch.size() < limit) {
                    break;
                }
                position = new FeedCursor(batch.getLast().score(), batch.getLast().id());
            }
            // Há itens mais antigos que o ZSET não cobre.
            if (found.size() < limit && floor > 0) {
                return fallback("exhausted", viewerId, cursor, limit, false);
            }
        } catch (DataAccessException e) {
            log.warn("Falha ao ler o feed pré-calculado de {}", viewer, e);
            return fallback("error", viewerId, cursor, limit, true);
        }
        if (hasUnfollowedAuthor(viewer, found)) {
            return fallback("stale", viewerId, cursor, limit, true);
        }
        if (properties.strategy() == Strategy.HYBRID) {
            found = mergeCelebrities(viewer, found, before);
        }
        return found.size() > limit ? found.subList(0, limit) : found;
    }

    private boolean hasUnfollowedAuthor(String viewer, List<PostView> found) {
        Set<String> authors = found.stream().map(PostView::authorId).collect(Collectors.toCollection(HashSet::new));
        authors.remove(viewer);
        return !authors.isEmpty() && graph.followedAmong(viewer, authors).size() < authors.size();
    }

    private List<PostView> mergeCelebrities(String viewer, List<PostView> pushed, FeedCursor before) {
        Set<String> celebrities = graph.followedByMoreThan(
                graph.followingIds(viewer), properties.celebrityThreshold());
        if (celebrities.isEmpty()) {
            return pushed;
        }
        int limit = Math.max(pushed.size(), 1);
        Map<String, PostView> merged = new LinkedHashMap<>();
        pushed.forEach(post -> merged.put(post.id(), post));
        posts.findFeedCandidates(celebrities, before == null ? null : before.id(), Math.max(limit, 51))
                .stream()
                .filter(post -> before == null || before.isAfter(post.createdAt().toEpochMilli(), post.id()))
                .forEach(post -> merged.put(post.id(), post));
        return new ArrayList<>(merged.values().stream().sorted(NEWEST_FIRST).toList());
    }

    private List<PostView> fallback(String reason, UUID viewerId, String cursor, int limit, boolean rebuild) {
        meters.counter("bafafa.timeline.fallback", "reason", reason).increment();
        if (rebuild) {
            rebuilder.rebuildAsync(viewerId.toString());
        }
        return pull.find(viewerId, cursor, limit);
    }
}
