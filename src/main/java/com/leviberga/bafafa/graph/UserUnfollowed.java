package com.leviberga.bafafa.graph;

import com.leviberga.bafafa.outbox.OutboxEvent;

public record UserUnfollowed(String followerId, String followeeId) implements OutboxEvent {
}
