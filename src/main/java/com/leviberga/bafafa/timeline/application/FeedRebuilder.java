package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.timeline.application.FeedStore.FeedItem;
import com.leviberga.bafafa.timeline.application.TimelineProperties.Strategy;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
class FeedRebuilder {

    static final int REBUILD_SIZE = 200;

    private final TimelineProperties properties;
    private final GraphApi graph;
    private final PostApi posts;
    private final FeedStore store;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000));

    FeedRebuilder(TimelineProperties properties, GraphApi graph, PostApi posts, FeedStore store) {
        this.properties = properties;
        this.graph = graph;
        this.posts = posts;
        this.store = store;
    }

    /** Melhor esforço: pedidos repetidos ou além da fila são descartados, o próximo acesso tenta de novo. */
    void rebuildAsync(String accountId) {
        if (!inFlight.add(accountId)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    rebuild(accountId);
                } catch (RuntimeException e) {
                    log.warn("Falha ao reconstruir o feed de {}", accountId, e);
                } finally {
                    inFlight.remove(accountId);
                }
            });
        } catch (RejectedExecutionException e) {
            inFlight.remove(accountId);
        }
    }

    void rebuild(String accountId) {
        Set<String> authors = new HashSet<>(graph.followingIds(accountId));
        if (properties.strategy() == Strategy.HYBRID) {
            authors.removeAll(graph.followedByMoreThan(authors, properties.celebrityThreshold()));
        }
        authors.add(accountId);
        // Apaga antes de consultar: um fan-out concorrente é somado, não perdido.
        store.delete(accountId);
        List<FeedItem> items = posts.findFeedCandidates(authors, null, REBUILD_SIZE).stream()
                .map(FanoutListener::item)
                .toList();
        if (!items.isEmpty()) {
            store.add(List.of(accountId), items);
            store.markReady(accountId, items.size() < REBUILD_SIZE ? 0 : items.getLast().score());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
