package com.leviberga.bafafa.discovery.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.profile.DiscoveryProfile;
import com.leviberga.bafafa.profile.ProfileApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DiscoveryService {

    private static final int MAX_LIMIT = 20;

    private final ProfileApi profiles;
    private final GraphApi graph;

    public Discovery.Page people(String rawQuery, UUID viewerId, int rawLimit) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.startsWith("@")) {
            query = query.substring(1).trim();
        }
        query = Normalizer.normalize(query.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
        if (query.codePointCount(0, query.length()) < 2) {
            throw new DiscoveryErrors.InvalidQuery();
        }
        List<DiscoveryProfile> found = profiles.search(query, clamp(rawLimit));
        Set<String> followed = viewerId == null ? Set.of() : graph.followedAmong(viewerId.toString(),
                found.stream().map(profile -> profile.id().toString()).toList());
        return new Discovery.Page(found.stream().map(profile -> card(profile, followed)).toList());
    }

    public Discovery.Page suggestions(UUID viewerId, int rawLimit) {
        int limit = clamp(rawLimit);
        Set<String> excluded = new HashSet<>(graph.followingIds(viewerId.toString()));
        excluded.add(viewerId.toString());
        List<DiscoveryProfile> selected = new ArrayList<>();
        long offset = 0;
        while (selected.size() < limit) {
            List<String> popular = graph.mostFollowedExcept(excluded, offset, limit);
            if (popular.isEmpty()) {
                break;
            }
            offset += popular.size();
            List<UUID> ids = popular.stream().map(UUID::fromString).toList();
            Map<UUID, DiscoveryProfile> found = profiles.discoveryProfiles(ids);
            for (UUID id : ids) {
                DiscoveryProfile profile = found.get(id);
                if (profile != null) {
                    selected.add(profile);
                    if (selected.size() == limit) {
                        break;
                    }
                }
            }
            if (popular.size() < limit) {
                break;
            }
        }
        if (selected.size() < limit) {
            Set<UUID> excludedIds = excluded.stream().map(UUID::fromString).collect(Collectors.toSet());
            selected.forEach(profile -> excludedIds.add(profile.id()));
            selected.addAll(profiles.recentExcept(excludedIds, limit - selected.size()));
        }
        return new Discovery.Page(selected.stream().map(profile -> card(profile, Set.of())).toList());
    }

    private static Discovery.ProfileCard card(DiscoveryProfile profile, Set<String> followed) {
        return new Discovery.ProfileCard(profile.id(), profile.handle(), profile.displayName(), profile.bio(),
                followed.contains(profile.id().toString()));
    }

    private static int clamp(int limit) {
        return Math.min(Math.max(limit, 1), MAX_LIMIT);
    }
}
