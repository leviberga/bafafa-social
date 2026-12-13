package com.leviberga.bafafa.profile;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class ProfileDiscoveryMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Test
    void backfillsExistingProfilesAndRequiresUniqueHandles() throws Exception {
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target("3").load().migrate();
        UUID id = UUID.randomUUID();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            try (var statement = connection.prepareStatement("""
                    INSERT INTO identity.account (id, email, handle, password_hash)
                    VALUES (?, 'migracao@exemplo.com', 'migracao', 'hash')
                    """)) {
                statement.setObject(1, id);
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("""
                    INSERT INTO profile.profile (account_id, display_name, bio, created_at, updated_at)
                    VALUES (?, 'Migração', '', now(), now())
                    """)) {
                statement.setObject(1, id);
                statement.executeUpdate();
            }
        }

        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .load().migrate();

        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            try (var result = statement.executeQuery("SELECT handle FROM profile.profile")) {
                result.next();
                assertEquals("migracao", result.getString(1));
            }
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("""
                    INSERT INTO profile.profile (account_id, handle, display_name, bio, created_at, updated_at)
                    VALUES (gen_random_uuid(), 'migracao', 'Duplicado', '', now(), now())
                    """));
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("""
                    INSERT INTO profile.profile (account_id, display_name, bio, created_at, updated_at)
                    VALUES (gen_random_uuid(), 'Sem handle', '', now(), now())
                    """));
        }
    }
}
