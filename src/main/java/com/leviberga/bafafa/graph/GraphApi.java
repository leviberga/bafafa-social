package com.leviberga.bafafa.graph;

import java.util.Set;
import java.util.Collection;
import java.util.List;

public interface GraphApi {
    Set<String> followingIds(String accountId);

    Set<String> followedAmong(String accountId, Collection<String> candidateIds);

    List<String> mostFollowedExcept(Collection<String> excludedIds, long offset, int limit);
}