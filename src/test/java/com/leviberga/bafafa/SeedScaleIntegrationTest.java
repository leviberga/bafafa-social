package com.leviberga.bafafa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfSystemProperty(named = "bafafa.seed.scale-test", matches = "true")
@SpringBootTest(properties = {
        "bafafa.seed.reset=true",
        "bafafa.seed.reference-time=2026-06-01T12:00:00Z",
        "bafafa.seed.output=target/seed-scale/users.json",
        "bafafa.outbox.poll-interval=PT1H"
})
@ActiveProfiles({"seed", "loadtest"})
@Import(TestcontainersConfiguration.class)
class SeedScaleIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MongoTemplate mongo;
    @Autowired SeedDataRunner runner;

    @AfterAll
    static void removeGeneratedCredentials() throws Exception {
        Files.deleteIfExists(Path.of("target", "seed-scale", "users.json"));
    }

    @Test
    void generatesDefaultDataset() throws Exception {
        assertEquals(5000, jdbc.queryForObject("select count(*) from public.bafafa_seed_accounts", Integer.class));
        assertEquals(100000, mongo.getDb().getCollection("post_stats").countDocuments());
        runner.run();
        assertEquals(5000, jdbc.queryForObject("select count(*) from public.bafafa_seed_accounts", Integer.class));
        assertEquals(100000, mongo.getDb().getCollection("post_stats").countDocuments());
    }
}
