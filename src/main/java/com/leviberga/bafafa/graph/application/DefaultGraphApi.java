package com.leviberga.bafafa.graph.application;

import com.leviberga.bafafa.graph.GraphApi;
import com.leviberga.bafafa.graph.domain.Follow;
import com.leviberga.bafafa.graph.domain.FollowRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Limit;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
class DefaultGraphApi implements GraphApi {

    private final FollowRepository follows;
    private final MongoTemplate mongo;

    @Override
    public Set<String> followingIds(String accountId) {
        return follows.findByFollowerId(accountId).stream()
                .map(Follow::getFolloweeId)
                .collect(Collectors.toSet());
    }

    @Override
    public FollowerPage followerIds(String accountId, String cursor, int limit) {
        Limit fetch = Limit.of(limit + 1);
        List<Follow> found = cursor == null
                ? follows.findByFolloweeIdOrderByIdDesc(accountId, fetch)
                : follows.findByFolloweeIdAndIdLessThanOrderByIdDesc(accountId, new ObjectId(cursor), fetch);
        String next = found.size() > limit ? found.get(limit - 1).getId().toHexString() : null;
        return new FollowerPage(found.stream().limit(limit).map(Follow::getFollowerId).toList(), next);
    }

    @Override
    public long followerCount(String accountId) {
        return follows.countByFolloweeId(accountId);
    }

    @Override
    public Set<String> followedByMoreThan(Collection<String> accountIds, long followers) {
        if (accountIds.isEmpty()) {
            return Set.of();
        }
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("followeeId").in(accountIds)),
                Aggregation.group("followeeId").count().as("followerCount"),
                Aggregation.match(Criteria.where("followerCount").gt(followers)));
        return mongo.aggregate(aggregation, Follow.class, Document.class).getMappedResults().stream()
                .map(document -> document.getString("_id"))
                .collect(Collectors.toSet());
    }

    @Override
    public Set<String> followedAmong(String accountId, Collection<String> candidateIds) {
        if (candidateIds.isEmpty()) {
            return Set.of();
        }
        return follows.findByFollowerIdAndFolloweeIdIn(accountId, candidateIds).stream()
                .map(Follow::getFolloweeId)
                .collect(Collectors.toSet());
    }

    @Override
    public List<String> mostFollowedExcept(Collection<String> excludedIds, long offset, int limit) {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("followeeId").nin(excludedIds)),
                Aggregation.group("followeeId").count().as("followerCount"),
                Aggregation.sort(Sort.by(Sort.Order.desc("followerCount"), Sort.Order.asc("_id"))),
                Aggregation.skip(offset),
                Aggregation.limit(limit));
        return mongo.aggregate(aggregation, Follow.class, Document.class).getMappedResults().stream()
                .map(document -> document.getString("_id"))
                .toList();
    }
}