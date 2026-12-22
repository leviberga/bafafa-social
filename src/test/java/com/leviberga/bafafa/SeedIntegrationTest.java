package com.leviberga.bafafa;

import com.leviberga.bafafa.engagement.EngagementApi;
import com.leviberga.bafafa.post.PostApi;
import com.leviberga.bafafa.profile.ProfileApi;
import com.leviberga.bafafa.ratelimit.RateLimitPolicy;
import com.leviberga.bafafa.ratelimit.RateLimiter;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "bafafa.seed.users=50",
        "bafafa.seed.posts-per-user=3",
        "bafafa.seed.random-seed=42",
        "bafafa.seed.reset=true",
        "bafafa.seed.reference-time=2026-06-01T12:00:00Z",
        "bafafa.seed.output=target/seed-test/users.json",
        "bafafa.outbox.poll-interval=PT1H"
})
@ActiveProfiles({"seed", "loadtest"})
@Import(TestcontainersConfiguration.class)
class SeedIntegrationTest {
    @Autowired SeedDataRunner runner;
    @Autowired MongoTemplate mongo;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired JwtDecoder decoder;
    @Autowired EngagementApi engagement;
    @Autowired PostApi posts;
    @Autowired ProfileApi profiles;
    @Autowired RateLimiter limiter;
    @Autowired PasswordEncoder passwords;

    @AfterAll
    static void removeGeneratedCredentials() throws Exception {
        Files.deleteIfExists(Path.of("target", "seed-test", "users.json"));
    }

    @Test
    void datasetIsConsistentAndReproducibleAndResetProtectsForeignData() throws Exception {
        assertEquals(50, jdbc.queryForObject("select count(*) from public.bafafa_seed_accounts", Integer.class));
        assertEquals(50, jdbc.queryForObject("select count(*) from profile.profile", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(distinct password_hash) from identity.account", Integer.class));
        String hash = jdbc.queryForObject("select password_hash from identity.account limit 1", String.class);
        assertTrue(passwords.matches("senha-seed-local-123", hash));
        Map<String, String> original = snapshot();
        validateDataset();

        JsonNode output = json.readTree(Files.readAllBytes(Path.of("target/seed-test/users.json")));
        assertEquals(50, output.size());
        var token = decoder.decode(output.get(0).get("accessToken").asString());
        assertEquals(Duration.ofHours(24), Duration.between(token.getIssuedAt(), token.getExpiresAt()));
        assertEquals(output.get(0).get("accountId").asString(), token.getSubject());
        UUID accountId = UUID.fromString(token.getSubject());
        assertTrue(profiles.cards(List.of(accountId)).containsKey(accountId));
        Document firstPost = collection("posts").find(Filters.eq("type", "POST")).first();
        String postId = firstPost.getObjectId("_id").toHexString();
        assertTrue(posts.findVisibleByIds(List.of(postId)).containsKey(postId));
        Document stats = collection("post_stats").find(Filters.eq("_id", firstPost.getObjectId("_id"))).first();
        var summary = engagement.summaries(List.of(postId), accountId).get(postId);
        assertEquals(stats.getLong("likeCount"), summary.likeCount());
        assertEquals(stats.getLong("repostCount"), summary.repostCount());
        var restrictivePolicy = new RateLimitPolicy(1, Duration.ofHours(1));
        for (int i = 0; i < 5; i++) {
            limiter.acquire(RateLimiter.Action.POST_CREATE, "seed-test:" + accountId, restrictivePolicy);
        }

        runner.run();
        assertEquals(original, snapshot());
        validateDataset();

        Document seedPost = collection("posts").find(Filters.eq("type", "POST")).first();
        ObjectId externalId = new ObjectId();
        collection("likes").insertOne(new Document("_id", externalId)
                .append("postId", seedPost.getObjectId("_id").toHexString())
                .append("userId", "external").append("createdAt", new java.util.Date()));
        try {
            assertThrows(IllegalStateException.class, () -> runner.run());
            assertEquals(1, collection("likes").countDocuments(Filters.eq("_id", externalId)));
            assertEquals(50, jdbc.queryForObject("select count(*) from public.bafafa_seed_accounts", Integer.class));
        } finally {
            collection("likes").deleteOne(Filters.eq("_id", externalId));
        }
    }

    private void validateDataset() {
        Map<String, Integer> following = new HashMap<>();
        Set<String> pairs = new HashSet<>();
        for (Document follow : collection("follows").find()) {
            String from = follow.getString("followerId");
            String to = follow.getString("followeeId");
            assertFalse(from.equals(to));
            assertTrue(pairs.add(from + ":" + to));
            following.merge(from, 1, Integer::sum);
        }
        assertEquals(50, following.size());
        assertTrue(following.values().stream().allMatch(n -> n >= 10 && n <= 49 && n <= 2000));

        Map<String, Integer> likes = new HashMap<>();
        Set<String> uniqueLikes = new HashSet<>();
        for (Document like : collection("likes").find()) {
            String id = like.getString("postId");
            assertTrue(uniqueLikes.add(id + ":" + like.getString("userId")));
            likes.merge(id, 1, Integer::sum);
        }
        Map<String, Integer> reposts = new HashMap<>();
        Set<String> uniqueReposts = new HashSet<>();
        int originals = 0;
        Instant reference = Instant.parse("2026-06-01T12:00:00Z");
        for (Document post : collection("posts").find()) {
            Instant created = post.getDate("createdAt").toInstant();
            assertEquals(created.getEpochSecond(), post.getObjectId("_id").getTimestamp());
            assertTrue(!created.isBefore(reference.minus(Duration.ofDays(90))) && !created.isAfter(reference));
            if ("POST".equals(post.getString("type"))) {
                originals++;
            } else {
                String original = post.getObjectId("repostOfId").toHexString();
                assertTrue(uniqueReposts.add(original + ":" + post.getString("authorId")));
                reposts.merge(original, 1, Integer::sum);
            }
        }
        assertEquals(150, originals);
        int stats = 0;
        for (Document stat : collection("post_stats").find()) {
            String id = stat.getObjectId("_id").toHexString();
            assertEquals((long) likes.getOrDefault(id, 0), stat.getLong("likeCount"));
            assertEquals((long) reposts.getOrDefault(id, 0), stat.getLong("repostCount"));
            stats++;
        }
        assertEquals(originals, stats);
    }

    private Map<String, String> snapshot() {
        Map<String, String> result = new HashMap<>();
        for (String name : List.of("follows", "likes", "posts", "post_stats")) {
            List<String> documents = new ArrayList<>();
            collection(name).find().forEach(doc -> documents.add(doc.toJson()));
            documents.sort(String::compareTo);
            result.put(name, String.join("\n", documents));
        }
        result.put("accounts", jdbc.queryForList(
                "select id, email, handle, status, created_at, updated_at from identity.account order by handle").toString());
        result.put("profiles", jdbc.queryForList(
                "select * from profile.profile order by handle").toString());
        return result;
    }

    private MongoCollection<Document> collection(String name) {
        return mongo.getDb().getCollection(name);
    }
}
