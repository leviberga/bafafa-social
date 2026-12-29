package com.leviberga.bafafa.post.domain;

import org.bson.types.ObjectId;
import org.springframework.data.domain.Limit;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PostRepository extends MongoRepository<Post, ObjectId> {

    List<Post> findByAuthorIdAndDeletedAtIsNullOrderByIdDesc(String authorId, Limit limit);

    List<Post> findByAuthorIdAndIdLessThanAndDeletedAtIsNullOrderByIdDesc(
            String authorId, ObjectId before, Limit limit);

    List<Post> findByAuthorIdInAndTypeInAndDeletedAtIsNullOrderByIdDesc(
            Collection<String> authorIds, Collection<PostType> types, Limit limit);

    List<Post> findByAuthorIdInAndTypeInAndIdLessThanAndDeletedAtIsNullOrderByIdDesc(
            Collection<String> authorIds, Collection<PostType> types, ObjectId before, Limit limit);

    List<Post> findByTypeAndDeletedAtIsNullOrderByIdDesc(PostType type, Limit limit);

    List<Post> findByTypeAndIdLessThanAndDeletedAtIsNullOrderByIdDesc(
            PostType type, ObjectId before, Limit limit);

    List<Post> findByAuthorIdAndRepostOfIdIn(String authorId, Collection<ObjectId> originals);

    List<Post> findByParentIdAndDeletedAtIsNullOrderByIdAsc(ObjectId parentId, Limit limit);

    List<Post> findByParentIdAndIdGreaterThanAndDeletedAtIsNullOrderByIdAsc(
            ObjectId parentId, ObjectId after, Limit limit);

    Optional<Post> findByAuthorIdAndRepostOfId(String authorId, ObjectId repostOfId);

    boolean existsByAuthorIdAndRepostOfId(String authorId, ObjectId repostOfId);

    long deleteByAuthorIdAndRepostOfId(String authorId, ObjectId repostOfId);

    long countByRepostOfIdAndDeletedAtIsNull(ObjectId repostOfId);
}