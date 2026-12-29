package com.leviberga.bafafa.graph.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.graph.UserFollowed;
import com.leviberga.bafafa.graph.UserUnfollowed;
import com.leviberga.bafafa.outbox.MongoTransactions;
import com.leviberga.bafafa.outbox.Outbox;
import com.leviberga.bafafa.graph.domain.Follow;
import com.leviberga.bafafa.graph.domain.FollowRepository;
import com.leviberga.bafafa.identity.IdentityApi;
import com.leviberga.bafafa.profile.AuthorCard;
import com.leviberga.bafafa.profile.ProfileApi;
import com.leviberga.bafafa.ratelimit.RateLimitPolicy;
import com.leviberga.bafafa.ratelimit.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FollowService {

    static final int MAX_FOLLOWING = 2000;
    private static final int MAX_PAGE_SIZE = 50;
    private static final RateLimitPolicy POLICY = new RateLimitPolicy(60, Duration.ofMinutes(1));

    private final FollowRepository follows;
    private final IdentityApi identity;
    private final ProfileApi profiles;
    private final GraphApi graph;
    private final RateLimiter rateLimiter;
    private final Clock clock;
    private final Outbox outbox;
    private final MongoTransactions mongoTx;
    private final Environment environment;

    public record FollowStats(long followerCount, long followingCount, boolean followedByMe) {
    }

    public record ProfileCard(UUID id, String handle, String displayName, String bio, boolean followedByMe) {
    }

    public record FollowPage(List<ProfileCard> items, String nextCursor) {
    }

    public void follow(UUID followerId, String handle) {
        rateLimiter.acquire(RateLimiter.Action.GRAPH_FOLLOW, "graph:follow:" + followerId, POLICY);
        String followee = resolve(handle);
        String follower = followerId.toString();

        if (follower.equals(followee)) {
            throw new GraphErrors.CannotFollowSelf();
        }
        if (follows.existsByFollowerIdAndFolloweeId(follower, followee)) {
            return; // idempotente
        }
        if (follows.countByFollowerId(follower) >= MAX_FOLLOWING) {
            throw new GraphErrors.FollowLimitReached();
        }
        try {
            Follow follow = Follow.of(follower, followee, clock.instant());
            if (fanoutEnabled()) {
                mongoTx.run(() -> {
                    follows.insert(follow);
                    outbox.append(new UserFollowed(follower, followee));
                });
            } else {
                follows.insert(follow);
            }
        } catch (DuplicateKeyException e) {
            // Requisição simultânea do mesmo usuário: o resultado é o mesmo.
        }
    }

    public void unfollow(UUID followerId, String handle) {
        rateLimiter.acquire(RateLimiter.Action.GRAPH_FOLLOW, "graph:follow:" + followerId, POLICY);
        String follower = followerId.toString();
        String followee = resolve(handle);
        if (!fanoutEnabled()) {
            follows.deleteByFollowerIdAndFolloweeId(follower, followee);
            return;
        }
        mongoTx.run(() -> {
            if (follows.deleteByFollowerIdAndFolloweeId(follower, followee) > 0) {
                outbox.append(new UserUnfollowed(follower, followee));
            }
        });
    }

    private boolean fanoutEnabled() {
        return !"pull".equalsIgnoreCase(environment.getProperty("bafafa.timeline.strategy", "pull"));
    }

    public FollowStats stats(String handle, UUID viewerId) {
        String account = resolve(handle);
        boolean followedByMe = viewerId != null
                && follows.existsByFollowerIdAndFolloweeId(viewerId.toString(), account);
        return new FollowStats(follows.countByFolloweeId(account), follows.countByFollowerId(account), followedByMe);
    }

    public FollowPage followers(String handle, UUID viewerId, String cursor, int rawLimit) {
        return list(handle, viewerId, cursor, rawLimit, true);
    }

    public FollowPage following(String handle, UUID viewerId, String cursor, int rawLimit) {
        return list(handle, viewerId, cursor, rawLimit, false);
    }

    private FollowPage list(String handle, UUID viewerId, String cursor, int rawLimit, boolean followers) {
        String accountId = resolve(handle);
        int size = Math.min(Math.max(rawLimit, 1), MAX_PAGE_SIZE);
        ObjectId before = parseCursor(cursor);
        Limit limit = Limit.of(size + 1);
        List<Follow> found;
        if (followers) {
            found = before == null ? follows.findByFolloweeIdOrderByIdDesc(accountId, limit)
                    : follows.findByFolloweeIdAndIdLessThanOrderByIdDesc(accountId, before, limit);
        } else {
            found = before == null ? follows.findByFollowerIdOrderByIdDesc(accountId, limit)
                    : follows.findByFollowerIdAndIdLessThanOrderByIdDesc(accountId, before, limit);
        }
        String nextCursor = found.size() > size ? found.get(size - 1).getId().toHexString() : null;
        List<UUID> ids = found.stream().limit(size)
                .map(follow -> UUID.fromString(followers ? follow.getFollowerId() : follow.getFolloweeId()))
                .toList();
        Map<UUID, AuthorCard> cards = profiles.cards(ids);
        Set<String> followed = viewerId == null ? Set.of()
                : graph.followedAmong(viewerId.toString(), ids.stream().map(UUID::toString).toList());
        List<ProfileCard> items = ids.stream().map(cards::get).filter(Objects::nonNull)
                .map(card -> new ProfileCard(card.accountId(), card.handle(), card.displayName(), card.bio(),
                        followed.contains(card.accountId().toString())))
                .toList();
        return new FollowPage(items, nextCursor);
    }

    private static ObjectId parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        if (!ObjectId.isValid(cursor)) {
            throw new GraphErrors.InvalidCursor();
        }
        return new ObjectId(cursor);
    }

    private String resolve(String handle) {
        return identity.findByHandle(handle.trim().toLowerCase(Locale.ROOT))
                .map(account -> account.id().toString())
                .orElseThrow(GraphErrors.ProfileNotFound::new);
    }
}