package com.leviberga.bafafa.graph;

import com.leviberga.bafafa.graph.application.FollowService;
import com.leviberga.bafafa.graph.domain.Follow;
import com.leviberga.bafafa.graph.domain.FollowRepository;
import com.leviberga.bafafa.identity.AccountSummary;
import com.leviberga.bafafa.identity.IdentityApi;
import com.leviberga.bafafa.profile.AuthorCard;
import com.leviberga.bafafa.profile.ProfileApi;
import com.leviberga.bafafa.ratelimit.RateLimiter;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FollowListServiceTest {

    @Test
    void defaultsAndCapsPageSizeWithoutLosingCursor() {
        FollowRepository follows = mock(FollowRepository.class);
        IdentityApi identity = mock(IdentityApi.class);
        ProfileApi profiles = mock(ProfileApi.class);
        GraphApi graph = mock(GraphApi.class);
        FollowService service = new FollowService(follows, identity, profiles, graph,
                mock(RateLimiter.class), Clock.systemUTC(), mock(com.leviberga.bafafa.outbox.Outbox.class),
                mock(com.leviberga.bafafa.outbox.MongoTransactions.class),
                mock(org.springframework.core.env.Environment.class));
        UUID owner = UUID.randomUUID();
        AccountSummary account = mock(AccountSummary.class);
        when(identity.findByHandle("owner")).thenReturn(Optional.of(account));
        when(account.id()).thenReturn(owner);
        List<Follow> relations = new ArrayList<>();
        List<Follow> followingRelations = new ArrayList<>();
        Map<UUID, AuthorCard> cards = new HashMap<>();
        for (int i = 0; i < 51; i++) {
            UUID id = UUID.randomUUID();
            Follow follow = Follow.of(id.toString(), owner.toString(), Instant.now());
            Follow following = Follow.of(owner.toString(), id.toString(), Instant.now());
            ObjectId relationId = new ObjectId();
            ReflectionTestUtils.setField(follow, "id", relationId);
            ReflectionTestUtils.setField(following, "id", relationId);
            relations.add(follow);
            followingRelations.add(following);
            cards.put(id, new AuthorCard(id, "u" + i, "Nome", ""));
        }
        when(profiles.cards(any())).thenReturn(cards);
        when(follows.findByFolloweeIdOrderByIdDesc(eq(owner.toString()), any(Limit.class)))
                .thenAnswer(invocation -> {
                    Limit limit = invocation.getArgument(1);
                    return relations.subList(0, limit.max());
                });
        when(follows.findByFollowerIdOrderByIdDesc(eq(owner.toString()), any(Limit.class)))
                .thenAnswer(invocation -> {
                    Limit limit = invocation.getArgument(1);
                    return followingRelations.subList(0, limit.max());
                });

        FollowService.FollowPage defaultPage = service.followers("owner", null, null, 20);
        assertEquals(20, defaultPage.items().size());
        assertEquals(relations.get(19).getId().toHexString(), defaultPage.nextCursor());
        FollowService.FollowPage cappedPage = service.followers("owner", null, null, 1000);
        assertEquals(50, cappedPage.items().size());
        assertEquals(relations.get(49).getId().toHexString(), cappedPage.nextCursor());
        FollowService.FollowPage minimumPage = service.followers("owner", null, null, 0);
        assertEquals(1, minimumPage.items().size());

        assertEquals(20, service.following("owner", null, null, 20).items().size());
        FollowService.FollowPage followingCapped = service.following("owner", null, null, 1000);
        assertEquals(50, followingCapped.items().size());
        assertEquals(relations.get(49).getId().toHexString(), followingCapped.nextCursor());
        assertEquals(1, service.following("owner", null, null, 0).items().size());
    }
}
