package com.leviberga.bafafa;

import java.util.UUID;

public interface SeedTokenIssuer {
    String issue(UUID accountId);
}
