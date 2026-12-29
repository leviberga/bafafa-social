package com.leviberga.bafafa.timeline;

import com.leviberga.bafafa.engagement.EngagementApi;
import com.leviberga.bafafa.engagement.EngagementSummary;
import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.identity.AccountSummary;
import com.leviberga.bafafa.identity.IdentityApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.post.PostView;
import com.leviberga.bafafa.post.PostViewPage;
import com.leviberga.bafafa.profile.AuthorCard;
import com.leviberga.bafafa.profile.ProfileApi;
import com.leviberga.bafafa.timeline.application.PullSource;
import com.leviberga.bafafa.timeline.application.Timeline;
import com.leviberga.bafafa.timeline.application.TimelineProperties;
import com.leviberga.bafafa.timeline.application.TimelineErrors;
import com.leviberga.bafafa.timeline.application.TimelineService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimelineServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private final GraphApi graph = mock(GraphApi.class);
    private final PostApi posts = mock(PostApi.class);
    private final ProfileApi profiles = mock(ProfileApi.class);
    private final EngagementApi engagement = mock(EngagementApi.class);
    private final IdentityApi identity = mock(IdentityApi.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final TimelineService service = new TimelineService(graph, posts, profiles, engagement, identity, meters,
            new PullSource(graph, posts), new TimelineProperties(TimelineProperties.Strategy.PULL, 1000));

    @Test
    void homeHydratesRepostsInOrderAndPaginatesByCandidateId() {
        UUID viewer = UUID.randomUUID();
        UUID followed = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        PostView ownPost = post("3", viewer, null);
        PostView repost = post("2", followed, "original");
        PostView original = post("original", author, null);
        PostView next = post("1", followed, null);
        Set<String> authors = Set.of(viewer.toString(), followed.toString());
        when(graph.followingIds(viewer.toString())).thenReturn(Set.of(followed.toString()));
        when(posts.findFeedCandidates(authors, "cursor", 3)).thenReturn(List.of(ownPost, repost, next));
        when(posts.findVisibleByIds(Set.of("original"))).thenReturn(Map.of("original", original));
        when(profiles.cards(Set.of(viewer, followed, author))).thenReturn(Map.of(
                viewer, card(viewer, "viewer"), followed, card(followed, "followed"), author, card(author, "author")));
        when(engagement.summaries(Set.of("3", "original"), viewer)).thenReturn(Map.of(
                "3", new EngagementSummary(1, 2, true, false),
                "original", new EngagementSummary(3, 4, false, true)));

        Timeline.Page page = service.home(viewer, "cursor", 2);

        assertEquals("2", page.nextCursor());
        assertEquals(List.of("POST", "REPOST"), page.items().stream().map(Timeline.Item::kind).toList());
        assertEquals(List.of("3", "original"), page.items().stream().map(item -> item.post().id()).toList());
        assertEquals("author", page.items().get(1).post().author().handle());
        assertEquals("followed", page.items().get(1).repostedBy().handle());
        assertEquals(new Timeline.Engagement(3, 4, false, true), page.items().get(1).post().engagement());
        assertNull(page.items().getFirst().repostedBy());
        verify(posts).findFeedCandidates(authors, "cursor", 3);
        assertEquals(1, meters.get("bafafa.timeline.home").tag("strategy", "pull").timer().count());
    }

    @Test
    void threadTimerRecordsFailuresWithoutTaggingPostIds() {
        assertThrows(TimelineErrors.PostNotFound.class, () -> service.thread("missing", null));
        var timer = meters.get("bafafa.timeline.thread").timer();
        assertEquals(1, timer.count());
        assertEquals(List.of(), timer.getId().getTags());
    }

    @Test
    void exploreClampsLimitsAndOmitsUnavailableOriginalsWithoutLosingCursor() {
        UUID author = UUID.randomUUID();
        PostView missingRepost = post("2", author, "deleted");
        PostView next = post("1", author, null);
        when(posts.findRecentPosts(null, 2)).thenReturn(List.of(missingRepost, next));
        when(posts.findVisibleByIds(Set.of("deleted"))).thenReturn(Map.of());

        Timeline.Page page = service.explore(null, null, 0);

        assertEquals(List.of(), page.items());
        assertEquals("2", page.nextCursor());
        service.explore(null, "older", 100);
        verify(posts).findRecentPosts("older", 51);
    }

    @Test
    void userFeedNormalizesHandleAndRejectsUnknownAuthor() {
        UUID author = UUID.randomUUID();
        when(identity.findByHandle("author")).thenReturn(Optional.of(new AccountSummary(author, "author")));
        when(posts.findFeedCandidates(Set.of(author.toString()), null, 2)).thenReturn(List.of());

        Timeline.Page page = service.ofUser(" Author ", null, null, 1);

        assertEquals(List.of(), page.items());
        assertNull(page.nextCursor());
        assertThrows(TimelineErrors.AuthorNotFound.class, () -> service.ofUser("ausente", null, null, 1));
    }

    @Test
    void repliesPreserveCursorAndSkipItemsWithoutHydration() {
        UUID author = UUID.randomUUID();
        PostView parent = post("parent", author, null);
        PostView reply = post("reply", author, null);
        when(posts.findVisibleByIds(List.of("parent"))).thenReturn(Map.of("parent", parent));
        when(posts.listReplies("parent", "old", 2)).thenReturn(new PostViewPage(List.of(reply), "next"));
        when(profiles.cards(Set.of(author))).thenReturn(Map.of());
        when(engagement.summaries(Set.of("reply"), null))
                .thenReturn(Map.of("reply", new EngagementSummary(0, 0, false, false)));

        Timeline.Page page = service.replies("parent", null, "old", 2);

        assertEquals(List.of(), page.items());
        assertEquals("next", page.nextCursor());
    }

    private static PostView post(String id, UUID author, String repostOfId) {
        return new PostView(id, author.toString(), repostOfId == null ? "POST" : "REPOST",
                null, null, "texto", NOW, repostOfId);
    }

    private static AuthorCard card(UUID id, String handle) {
        return new AuthorCard(id, handle, handle, "");
    }
}
