package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.post.PostView;

import java.util.List;
import java.util.UUID;

/** De onde vêm os candidatos do feed home; a hidratação ? comum a todas as fontes. */
public interface FeedCandidateSource {

    /** At? {@code limit} posts e reposts anteriores ao cursor, do mais novo para o mais antigo. */
    List<PostView> find(UUID viewerId, String cursor, int limit);

    default String cursorFor(PostView last) {
        return last.id();
    }
}
