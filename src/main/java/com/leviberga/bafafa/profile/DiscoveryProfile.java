package com.leviberga.bafafa.profile;

import java.util.UUID;

public record DiscoveryProfile(UUID id, String handle, String displayName, String bio) {
}
