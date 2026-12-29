package com.leviberga.bafafa.post;

import com.leviberga.bafafa.outbox.OutboxEvent;

import java.time.Instant;

public record PostCreated(String postId, String authorId, Instant createdAt) implements OutboxEvent {
}
