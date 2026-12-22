package com.leviberga.bafafa;

import com.mongodb.client.MongoClient;
import com.mongodb.ServerAddress;
import com.mongodb.connection.ClusterDescription;
import com.mongodb.connection.ClusterSettings;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SeedSafetyTest {
    private final Environment environment = mock(Environment.class);
    private final DataSource dataSource = mock(DataSource.class);
    private final MongoClient mongo = mock(MongoClient.class);
    private final MongoTemplate template = mock(MongoTemplate.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LettuceConnectionFactory redis = localRedis();
    private final SeedDataRunner runner = new SeedDataRunner(
            new SeedProperties(50, 3, 42, true, "local-only", null, Path.of("target", "users.json")),
            environment, dataSource, redis, jdbc, mock(TransactionTemplate.class), mongo, template,
            mock(PasswordEncoder.class), mock(SeedTokenIssuer.class), mock(JsonMapper.class), Clock.systemUTC());

    @Test
    void productionIsRejectedBeforeConnecting() {
        when(environment.matchesProfiles("prod")).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> runner.run());
        verifyNoInteractions(dataSource, mongo, template, jdbc);
    }

    @Test
    void remotePostgresIsRejectedBeforeMongoOrWrites() throws Exception {
        when(environment.matchesProfiles("loadtest")).thenReturn(true);
        when(environment.getProperty("bafafa.auth.access-token-ttl", Duration.class)).thenReturn(Duration.ofHours(24));
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:postgresql://db.example.invalid:5432/bafafa");
        assertThrows(IllegalStateException.class, () -> runner.run());
        verifyNoInteractions(mongo, template, jdbc);
    }

    @Test
    void seedWithoutLoadtestCannotCreateLongLivedTokens() {
        assertThrows(IllegalStateException.class, () -> runner.run());
        verifyNoInteractions(dataSource, mongo, template, jdbc);
    }

    @Test
    void remoteMongoIsRejectedBeforeWrites() throws Exception {
        when(environment.matchesProfiles("loadtest")).thenReturn(true);
        when(environment.getProperty("bafafa.auth.access-token-ttl", Duration.class)).thenReturn(Duration.ofHours(24));
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:postgresql://localhost:5432/bafafa");
        ClusterDescription cluster = mock(ClusterDescription.class);
        ClusterSettings settings = mock(ClusterSettings.class);
        when(mongo.getClusterDescription()).thenReturn(cluster);
        when(cluster.getClusterSettings()).thenReturn(settings);
        when(settings.getHosts()).thenReturn(List.of(new ServerAddress("mongo.example.invalid", 27017)));
        assertThrows(IllegalStateException.class, () -> runner.run());
        verifyNoInteractions(jdbc, template);
    }

    @Test
    void remoteRedisIsRejectedBeforeDatabaseConnections() {
        when(environment.matchesProfiles("loadtest")).thenReturn(true);
        when(environment.getProperty("bafafa.auth.access-token-ttl", Duration.class)).thenReturn(Duration.ofHours(24));
        when(redis.getHostName()).thenReturn("redis.example.invalid");
        assertThrows(IllegalStateException.class, () -> runner.run());
        verifyNoInteractions(dataSource, mongo, template, jdbc);
    }

    private static LettuceConnectionFactory localRedis() {
        LettuceConnectionFactory redis = mock(LettuceConnectionFactory.class);
        when(redis.getHostName()).thenReturn("localhost");
        return redis;
    }
}
