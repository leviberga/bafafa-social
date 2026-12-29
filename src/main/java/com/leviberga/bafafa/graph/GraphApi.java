package com.leviberga.bafafa.graph;

import java.util.Set;
import java.util.Collection;
import java.util.List;

public interface GraphApi {
    record FollowerPage(List<String> ids, String nextCursor) {
    }

    Set<String> followingIds(String accountId);

    FollowerPage followerIds(String accountId, String cursor, int limit);

    long followerCount(String accountId);

    Set<String> followedByMoreThan(Collection<String> accountIds, long followers);

    Set<String> followedAmong(String accountId, Collection<String> candidateIds);

    List<String> mostFollowedExcept(Collection<String> excludedIds, long offset, int limit);
}