package com.leviberga.bafafa.discovery;

import com.leviberga.bafafa.discovery.application.Discovery;
import com.leviberga.bafafa.discovery.application.DiscoveryService;
import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.profile.DiscoveryProfile;
import com.leviberga.bafafa.profile.ProfileApi;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiscoveryServiceTest {

    @Test
    void suggestionsSkipMissingProfilesAndFillWithRecentAccounts() {
        ProfileApi profiles = mock(ProfileApi.class);
        GraphApi graph = mock(GraphApi.class);
        DiscoveryService service = new DiscoveryService(profiles, graph);
        UUID viewer = UUID.randomUUID();
        UUID followed = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        UUID popular = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        DiscoveryProfile popularProfile = new DiscoveryProfile(popular, "popular", "Popular", "");
        DiscoveryProfile recentProfile = new DiscoveryProfile(recent, "recent", "Recent", "bio");
        Set<String> excluded = Set.of(viewer.toString(), followed.toString());

        when(graph.followingIds(viewer.toString())).thenReturn(Set.of(followed.toString()));
        when(graph.mostFollowedExcept(excluded, 0, 3))
                .thenReturn(List.of(missing.toString(), popular.toString()));
        when(profiles.discoveryProfiles(List.of(missing, popular))).thenReturn(Map.of(popular, popularProfile));
        when(profiles.recentExcept(Set.of(viewer, followed, popular), 2)).thenReturn(List.of(recentProfile));

        Discovery.Page page = service.suggestions(viewer, 3);

        assertEquals(List.of(popular, recent), page.items().stream().map(Discovery.ProfileCard::id).toList());
        assertEquals(false, page.items().getFirst().followedByMe());
        verify(profiles).recentExcept(Set.of(viewer, followed, popular), 2);
    }

    @Test
    void peopleAndSuggestionsEnforceMaximumLimit() {
        ProfileApi profiles = mock(ProfileApi.class);
        GraphApi graph = mock(GraphApi.class);
        DiscoveryService service = new DiscoveryService(profiles, graph);
        UUID viewer = UUID.randomUUID();
        when(profiles.search("teste", 20)).thenReturn(List.of());
        when(graph.followingIds(viewer.toString())).thenReturn(Set.of());
        when(graph.mostFollowedExcept(anyCollection(), eq(0L), eq(20))).thenReturn(List.of());
        when(profiles.recentExcept(anyCollection(), eq(20))).thenReturn(List.of());

        service.people(" teste ", null, 100);
        service.suggestions(viewer, 100);

        verify(profiles).search("teste", 20);
        verify(profiles).recentExcept(Set.of(viewer), 20);
    }

    @Test
    void suggestionsContinueThroughPopularPagesWithMissingProfiles() {
        ProfileApi profiles = mock(ProfileApi.class);
        GraphApi graph = mock(GraphApi.class);
        DiscoveryService service = new DiscoveryService(profiles, graph);
        UUID viewer = UUID.randomUUID();
        UUID missing1 = UUID.randomUUID();
        UUID missing2 = UUID.randomUUID();
        UUID popular = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        Set<String> excluded = Set.of(viewer.toString());
        when(graph.followingIds(viewer.toString())).thenReturn(Set.of());
        when(graph.mostFollowedExcept(excluded, 0, 2))
                .thenReturn(List.of(missing1.toString(), missing2.toString()));
        when(graph.mostFollowedExcept(excluded, 2, 2)).thenReturn(List.of(popular.toString()));
        when(profiles.discoveryProfiles(List.of(missing1, missing2))).thenReturn(Map.of());
        when(profiles.discoveryProfiles(List.of(popular)))
                .thenReturn(Map.of(popular, new DiscoveryProfile(popular, "popular", "Popular", "")));
        when(profiles.recentExcept(Set.of(viewer, popular), 1))
                .thenReturn(List.of(new DiscoveryProfile(recent, "recent", "Recent", "")));

        Discovery.Page page = service.suggestions(viewer, 2);

        assertEquals(List.of(popular, recent), page.items().stream().map(Discovery.ProfileCard::id).toList());
        verify(graph).mostFollowedExcept(excluded, 2, 2);
    }
}
