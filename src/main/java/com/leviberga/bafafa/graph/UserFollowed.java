package com.leviberga.bafafa.graph;

import com.leviberga.bafafa.outbox.OutboxEvent;

public record UserFollowed(String followerId, String followeeId) implements OutboxEvent {
}
