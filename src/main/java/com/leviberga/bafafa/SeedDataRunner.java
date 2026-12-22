package com.leviberga.bafafa;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
@Profile("seed")
@EnableConfigurationProperties(SeedProperties.class)
class SeedDataRunner implements CommandLineRunner {
    private static final String MARKER = "bafafa-seed-v1";
    private static final List<String> COLLECTIONS = List.of("follows", "likes", "posts", "post_stats");
    private final SeedProperties properties;
    private final Environment environment;
    private final DataSource dataSource;
    private final RedisConnectionFactory redis;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final MongoClient mongo;
    private final org.springframework.data.mongodb.core.MongoTemplate template;
    private final PasswordEncoder passwords;
    private final SeedTokenIssuer tokens;
    private final JsonMapper json;
    private final Clock clock;

    SeedDataRunner(SeedProperties properties, Environment environment, DataSource dataSource,
                   RedisConnectionFactory redis, JdbcTemplate jdbc,
                   TransactionTemplate transactions, MongoClient mongo,
                   org.springframework.data.mongodb.core.MongoTemplate template,
                   PasswordEncoder passwords, SeedTokenIssuer tokens, JsonMapper json, Clock clock) {
        this.properties = properties;
        this.environment = environment;
        this.dataSource = dataSource;
        this.redis = redis;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.mongo = mongo;
        this.template = template;
        this.passwords = passwords;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void run(String... args) throws Exception {
        verifySafety();
        initializeRegistry();
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from public.bafafa_seed_run where id = 1)", Boolean.class));
        if (exists && !properties.reset()) {
            throw new IllegalStateException("Seed já existe; use bafafa.seed.reset=true para substituí-lo");
        }
        Instant reference = referenceTime(exists);
        if (exists) {
            reset();
        }
        create(reference);
    }

    private void verifySafety() throws Exception {
        if (environment.matchesProfiles("prod")) {
            throw new IllegalStateException("Seed recusado com o perfil prod");
        }
        if (!environment.matchesProfiles("loadtest")) {
            throw new IllegalStateException("Ative os perfis seed e loadtest juntos para gerar tokens de 24h");
        }
        Duration tokenTtl = environment.getProperty("bafafa.auth.access-token-ttl", Duration.class);
        if (!Duration.ofHours(24).equals(tokenTtl)) {
            throw new IllegalStateException("Seed requer bafafa.auth.access-token-ttl=24h no perfil loadtest");
        }
        if (!(redis instanceof LettuceConnectionFactory lettuce)
                || lettuce.getClusterConfiguration() != null || lettuce.getSentinelConfiguration() != null
                || lettuce.getSocketConfiguration() != null || !loopback(lettuce.getHostName())) {
            throw new IllegalStateException("Seed requer Redis standalone em localhost");
        }
        try (Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            if (!url.startsWith("jdbc:postgresql://")) {
                throw new IllegalStateException("Seed requer conexão PostgreSQL explícita em localhost");
            }
            URI uri = URI.create(url.substring("jdbc:".length()));
            if (!loopback(uri.getHost())) {
                throw new IllegalStateException("Seed recusado: PostgreSQL não está em localhost");
            }
        }
        var cluster = mongo.getClusterDescription();
        var settings = cluster.getClusterSettings();
        if (settings.getSrvHost() != null || settings.getHosts().isEmpty()
                || settings.getHosts().stream().anyMatch(server -> !loopback(server.getHost()))) {
            throw new IllegalStateException("Seed recusado: conexão MongoDB configurada fora de localhost");
        }
        template.getDb().runCommand(new Document("ping", 1));
        var servers = mongo.getClusterDescription().getServerDescriptions();
        if (servers.isEmpty() || servers.stream().anyMatch(server -> !loopback(server.getAddress().getHost()))) {
            throw new IllegalStateException("Seed recusado: MongoDB não está exclusivamente em localhost");
        }
    }

    private static boolean loopback(String host) {
        return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
                || "::1".equals(host) || "[::1]".equals(host);
    }

    private void initializeRegistry() {
        jdbc.execute("""
                create table if not exists public.bafafa_seed_run (
                    id integer primary key check (id = 1),
                    random_seed bigint not null,
                    reference_time timestamptz not null
                )
                """);
        jdbc.execute("""
                create table if not exists public.bafafa_seed_accounts (
                    account_id uuid primary key
                )
                """);
    }

    private Instant referenceTime(boolean exists) {
        if (properties.referenceTime() != null) {
            return properties.referenceTime().truncatedTo(ChronoUnit.SECONDS);
        }
        if (exists) {
            return jdbc.queryForObject("select reference_time from public.bafafa_seed_run where id=1",
                    (rs, row) -> rs.getTimestamp(1).toInstant());
        }
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private void reset() {
        List<UUID> ids = jdbc.query("select account_id from public.bafafa_seed_accounts",
                (rs, row) -> rs.getObject(1, UUID.class));
        if (!ids.isEmpty()) {
            Long refreshCount = jdbc.queryForObject("""
                    select count(*) from identity.refresh_token
                    where account_id in (select account_id from public.bafafa_seed_accounts)
                    """, Long.class);
            if (refreshCount != null && refreshCount > 0) {
                throw new IllegalStateException("Reset recusado: contas seed possuem refresh tokens não criados pelo seed");
            }
            List<String> userIds = ids.stream().map(UUID::toString).toList();
            for (int i = 0; i < userIds.size(); i += 500) {
                List<String> chunk = userIds.subList(i, Math.min(i + 500, userIds.size()));
                requireNoForeign("follows", Filters.or(Filters.in("followerId", chunk), Filters.in("followeeId", chunk)));
                requireNoForeign("likes", Filters.in("userId", chunk));
                requireNoForeign("posts", Filters.in("authorId", chunk));
            }
        }
        List<ObjectId> postIds = new ArrayList<>();
        collection("posts").find(Filters.eq("seedMarker", MARKER))
                .projection(new Document("_id", 1)).forEach(doc -> {
                    postIds.add(doc.getObjectId("_id"));
                    if (postIds.size() == 500) {
                        checkForeignPosts(postIds);
                        postIds.clear();
                    }
                });
        if (!postIds.isEmpty()) {
            checkForeignPosts(postIds);
        }
        for (String name : COLLECTIONS) {
            collection(name).deleteMany(Filters.eq("seedMarker", MARKER));
        }
        transactions.executeWithoutResult(status -> {
            jdbc.update("delete from profile.profile where account_id in (select account_id from public.bafafa_seed_accounts)");
            jdbc.update("delete from identity.account where id in (select account_id from public.bafafa_seed_accounts)");
            jdbc.update("delete from public.bafafa_seed_accounts");
            jdbc.update("delete from public.bafafa_seed_run where id=1");
        });
    }

    private void checkForeignPosts(List<ObjectId> ids) {
        requireNoForeign("likes", Filters.in("postId", ids.stream().map(ObjectId::toHexString).toList()));
        requireNoForeign("posts", Filters.in("repostOfId", ids));
        requireNoForeign("posts", Filters.in("parentId", ids));
        requireNoForeign("post_stats", Filters.in("_id", ids));
    }

    private void requireNoForeign(String name, Bson references) {
        if (collection(name).countDocuments(Filters.and(Filters.ne("seedMarker", MARKER), references)) > 0) {
            throw new IllegalStateException("Reset recusado: " + name + " contém dados externos vinculados ao seed");
        }
    }

    private MongoCollection<Document> collection(String name) {
        return template.getDb().getCollection(name);
    }

    private void create(Instant reference) throws Exception {
        SeedDataGenerator generator = new SeedDataGenerator(properties.randomSeed(), properties.users(), reference);
        List<SeedDataGenerator.User> users = generator.users(properties.randomSeed());
        String hash = passwords.encode(properties.password());
        transactions.executeWithoutResult(status -> {
            jdbc.update("insert into public.bafafa_seed_run(id, random_seed, reference_time) values(1, ?, ?)",
                    properties.randomSeed(), Timestamp.from(reference));
            for (int offset = 0; offset < users.size(); offset += 500) {
                List<SeedDataGenerator.User> chunk = users.subList(offset, Math.min(offset + 500, users.size()));
                jdbc.batchUpdate("""
                        insert into identity.account(id,email,handle,password_hash,status,created_at,updated_at)
                        values(?,?,?,?, 'ACTIVE',?,?)
                        """, chunk, 500, (ps, user) -> {
                    ps.setObject(1, user.id());
                    ps.setString(2, user.handle() + "@seed.invalid");
                    ps.setString(3, user.handle());
                    ps.setString(4, hash);
                    ps.setTimestamp(5, Timestamp.from(reference.minus(100, ChronoUnit.DAYS)));
                    ps.setTimestamp(6, Timestamp.from(reference.minus(100, ChronoUnit.DAYS)));
                });
                jdbc.batchUpdate("""
                        insert into profile.profile(account_id,display_name,bio,created_at,updated_at,handle)
                        values(?,?, '',?,?,?)
                        """, chunk, 500, (ps, user) -> {
                    ps.setObject(1, user.id());
                    ps.setString(2, user.name());
                    ps.setTimestamp(3, Timestamp.from(reference.minus(100, ChronoUnit.DAYS)));
                    ps.setTimestamp(4, Timestamp.from(reference.minus(100, ChronoUnit.DAYS)));
                    ps.setString(5, user.handle());
                });
                jdbc.batchUpdate("insert into public.bafafa_seed_accounts(account_id) values(?)",
                        chunk, 500, (ps, user) -> ps.setObject(1, user.id()));
            }
        });

        int[] followers = new int[users.size()];
        int[] following = new int[users.size()];
        long follows = 0;
        long likes = 0;
        long reposts = 0;
        {
            MongoBatches batches = new MongoBatches();
            for (int i = 0; i < users.size(); i++) {
                Set<Integer> targets = generator.follows(i);
                following[i] = targets.size();
                for (int target : targets.stream().sorted().toList()) {
                    Instant time = generator.postTime();
                    batches.add("follows", doc(generator.objectId(time))
                            .append("followerId", users.get(i).id().toString())
                            .append("followeeId", users.get(target).id().toString())
                            .append("createdAt", Date.from(time)));
                    followers[target]++;
                    follows++;
                }
            }
            for (int author = 0; author < users.size(); author++) {
                for (int n = 0; n < properties.postsPerUser(); n++) {
                    Instant time = generator.postTime();
                    ObjectId postId = generator.objectId(time);
                    batches.add("posts", doc(postId).append("authorId", users.get(author).id().toString())
                            .append("type", "POST").append("text", "Um dia de cada vez! Publicação " + n + ".")
                            .append("createdAt", Date.from(time)));
                    int likeCount = Math.min(users.size(), generator.nextInt(4) + followers[author] / 100);
                    int repostCount = Math.min(users.size(), generator.nextInt(2) + followers[author] / 300);
                    for (int actor : sample(generator, users.size(), likeCount)) {
                        Instant when = generator.interactionTime(time);
                        batches.add("likes", doc(generator.objectId(when)).append("postId", postId.toHexString())
                                .append("userId", users.get(actor).id().toString()).append("createdAt", Date.from(when)));
                    }
                    for (int actor : sample(generator, users.size(), repostCount)) {
                        Instant when = generator.interactionTime(time);
                        batches.add("posts", doc(generator.objectId(when))
                                .append("authorId", users.get(actor).id().toString()).append("type", "REPOST")
                                .append("repostOfId", postId).append("createdAt", Date.from(when)));
                    }
                    batches.add("post_stats", doc(postId).append("likeCount", (long) likeCount)
                            .append("repostCount", (long) repostCount));
                    likes += likeCount;
                    reposts += repostCount;
                }
            }
            batches.flushAll();
        }
        List<SeedOutput> output = new ArrayList<>(users.size());
        for (int i = 0; i < users.size(); i++) {
            var user = users.get(i);
            output.add(new SeedOutput(user.handle(), user.id(), tokens.issue(user.id()), following[i]));
        }
        Path target = properties.output().toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "users-", ".json.tmp");
        try {
            try (var stream = Files.newOutputStream(temporary)) {
                json.writeValue(stream, output);
            }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
        Arrays.sort(followers);
        System.out.printf("Seed: usuários=%d posts=%d follows=%d curtidas=%d reposts=%d seguidores p50=%d p95=%d p99=%d máximo=%d referência=%s%n",
                users.size(), (long) users.size() * properties.postsPerUser(), follows, likes, reposts,
                percentile(followers, .5), percentile(followers, .95), percentile(followers, .99),
                followers[followers.length - 1], reference);
    }

    private static int percentile(int[] sorted, double percentile) {
        return sorted[(int) Math.ceil(percentile * sorted.length) - 1];
    }

    private static Set<Integer> sample(SeedDataGenerator generator, int size, int count) {
        Set<Integer> result = new java.util.TreeSet<>();
        while (result.size() < count) {
            result.add(generator.nextInt(size));
        }
        return result;
    }

    private static Document doc(ObjectId id) {
        return new Document("_id", id).append("seedMarker", MARKER);
    }

    private record SeedOutput(String handle, UUID accountId, String accessToken, int followingCount) {
    }

    private final class MongoBatches {
        private final java.util.Map<String, List<Document>> buffers = new java.util.LinkedHashMap<>();

        MongoBatches() {
            COLLECTIONS.forEach(name -> buffers.put(name, new ArrayList<>()));
        }

        void add(String collection, Document value) {
            List<Document> buffer = buffers.get(collection);
            buffer.add(value);
            if (buffer.size() == 1000) {
                flush(collection, buffer);
            }
        }

        private void flush(String name, List<Document> buffer) {
            if (!buffer.isEmpty()) {
                collection(name).insertMany(buffer);
                buffer.clear();
            }
        }

        void flushAll() {
            buffers.forEach(this::flush);
        }
    }
}
