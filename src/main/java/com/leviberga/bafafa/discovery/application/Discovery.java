package com.leviberga.bafafa.discovery.application;

import java.util.List;
import java.util.UUID;

public final class Discovery {

    private Discovery() {
    }

    public record Page(List<ProfileCard> items) {
    }

    public record ProfileCard(UUID id, String handle, String displayName, String bio, boolean followedByMe) {
    }
}
