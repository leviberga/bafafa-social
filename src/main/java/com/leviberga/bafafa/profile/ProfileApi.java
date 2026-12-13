package com.leviberga.bafafa.profile;

import java.util.Collection;
import java.util.Map;
import java.util.List;
import java.util.UUID;

public interface ProfileApi {

    Map<UUID, AuthorCard> cards(Collection<UUID> accountIds);

    List<DiscoveryProfile> search(String query, int limit);

    Map<UUID, DiscoveryProfile> discoveryProfiles(Collection<UUID> accountIds);

    List<DiscoveryProfile> recentExcept(Collection<UUID> excludedIds, int limit);
}