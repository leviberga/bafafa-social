package com.leviberga.bafafa.graph.domain;

import org.bson.types.ObjectId;
import org.springframework.data.domain.Limit;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Collection;

public interface FollowRepository extends MongoRepository<Follow, ObjectId> {

    boolean existsByFollowerIdAndFolloweeId(String followerId, String followeeId);

    long deleteByFollowerIdAndFolloweeId(String followerId, String followeeId);

    long countByFollowerId(String followerId);

    long countByFolloweeId(String followeeId);

    List<Follow> findByFollowerId(String followerId);

    List<Follow> findByFollowerIdAndFolloweeIdIn(String followerId, Collection<String> followeeIds);

    List<Follow> findByFolloweeIdOrderByIdDesc(String followeeId, Limit limit);

    List<Follow> findByFolloweeIdAndIdLessThanOrderByIdDesc(String followeeId, ObjectId before, Limit limit);

    List<Follow> findByFollowerIdOrderByIdDesc(String followerId, Limit limit);

    List<Follow> findByFollowerIdAndIdLessThanOrderByIdDesc(String followerId, ObjectId before, Limit limit);
}