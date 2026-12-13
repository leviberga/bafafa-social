package com.leviberga.bafafa.profile.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProfileRepository extends JpaRepository<Profile, UUID> {

    @Query(value = """
            SELECT * FROM profile.profile p
            WHERE profile.normalize_search(p.handle) LIKE profile.normalize_search(:prefix) ESCAPE '!'
               OR profile.normalize_search(p.display_name) LIKE profile.normalize_search(:contains) ESCAPE '!'
               OR profile.normalize_search(p.display_name) OPERATOR(public.%) profile.normalize_search(:query)
            ORDER BY CASE
                WHEN profile.normalize_search(p.handle) = profile.normalize_search(:query) THEN 0
                WHEN profile.normalize_search(p.handle) LIKE profile.normalize_search(:prefix) ESCAPE '!' THEN 1
                ELSE 2 END,
                similarity(profile.normalize_search(p.display_name), profile.normalize_search(:query)) DESC,
                p.handle ASC
            """, nativeQuery = true)
    List<Profile> search(@Param("query") String query, @Param("prefix") String prefix,
                         @Param("contains") String contains, Pageable pageable);

    List<Profile> findByAccountIdNotInOrderByCreatedAtDescAccountIdDesc(
            Collection<UUID> excludedIds, Pageable pageable);
}