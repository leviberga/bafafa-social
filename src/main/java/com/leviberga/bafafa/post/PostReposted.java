package com.leviberga.bafafa.post;

import com.leviberga.bafafa.outbox.OutboxEvent;

import java.time.Instant;

/** {@code createdAt} ? nulo em mensagens gravadas antes de o campo existir. */
public record PostReposted(String originalPostId, String repostId, String userId, Instant createdAt)
        implements OutboxEvent {
}
