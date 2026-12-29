package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.post.PostView;
import lombok.RequiredArgsConstructor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Fan-out na leitura: consulta os posts das contas seguidas. */
@RequiredArgsConstructor
public class PullSource implements FeedCandidateSource {

    private final GraphApi graph;
    private final PostApi posts;

    @Override
    public List<PostView> find(UUID viewerId, String cursor, int limit) {
        Set<String> authors = new HashSet<>(graph.followingIds(viewerId.toString()));
        authors.add(viewerId.toString());
        // Aceita tamb?m o cursor do feed pr?-calculado, usado no fallback.
        FeedCursor precomputed = FeedCursor.parse(cursor);
        return posts.findFeedCandidates(authors, precomputed == null ? cursor : precomputed.id(), limit);
    }
}
