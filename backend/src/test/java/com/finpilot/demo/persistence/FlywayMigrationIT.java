package com.finpilot.demo.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.finpilot.support.PostgresIntegrationTest;

/**
 * Verifies Flyway V1 against real PostgreSQL: it applied from an empty database, produced the expected
 * columns/types, and the database itself enforces the CHECK constraints (not just Java code).
 */
@PostgresIntegrationTest
class FlywayMigrationIT {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void allMigrationsApplySuccessfullyFromAnEmptyDatabase() {
        MigrationInfo[] applied = flyway.info().applied();
        assertThat(applied).extracting(m -> m.getVersion().getVersion()).startsWith("1", "2");
        assertThat(applied).extracting(MigrationInfo::getDescription)
                .startsWith("demo workspace foundation", "demo actors and sessions");
        assertThat(applied).extracting(MigrationInfo::getState).containsOnly(MigrationState.SUCCESS);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void sessionAndActorTablesEnforceTheirConstraints() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO demo_sessions (id, workspace_id, active_actor_id, token_hash, created_at, last_seen_at,"
                        + " absolute_expires_at) VALUES (gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),"
                        + " '\\x00'::bytea, now(), now(), now() + interval '1 hour')"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname IN"
                + " ('ck_demo_sessions_token_hash_length', 'fk_demo_sessions_active_actor',"
                + " 'fk_demo_actor_roles_actor', 'uk_demo_actors_workspace_actor_key')", Integer.class))
                .isEqualTo(4);
    }

    @Test
    void demoWorkspacesTableHasExpectedColumns() {
        List<Map<String, Object>> columns = jdbc.queryForList("""
                SELECT column_name, data_type, is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'demo_workspaces'
                ORDER BY ordinal_position""");

        assertThat(columns).extracting(c -> c.get("column_name"))
                .containsExactly("id", "seed_version", "status", "created_at", "expires_at");
        assertThat(columns).extracting(c -> c.get("data_type"))
                .containsExactly("uuid", "integer", "character varying",
                        "timestamp with time zone", "timestamp with time zone");
        assertThat(columns).extracting(c -> c.get("is_nullable")).containsOnly("NO");
    }

    @Test
    void cleanupIndexExists() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE tablename = 'demo_workspaces' AND indexname = ?",
                Integer.class, "ix_demo_workspaces_status_expires_at");
        assertThat(count).isEqualTo(1);
    }

    @Test
    void databaseRejectsUnknownStatus() {
        assertThatThrownBy(() -> insert("'DELETED'", 1, "now() + interval '1 hour'"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_demo_workspaces_status");
    }

    @Test
    void databaseRejectsNonPositiveSeedVersion() {
        assertThatThrownBy(() -> insert("'ACTIVE'", 0, "now() + interval '1 hour'"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_demo_workspaces_seed_version");
    }

    @Test
    void databaseRejectsExpiryBeforeCreation() {
        assertThatThrownBy(() -> insert("'ACTIVE'", 1, "now() - interval '1 hour'"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_demo_workspaces_expiry_after_creation");
    }

    private void insert(String statusLiteral, int seedVersion, String expiresAtExpression) {
        jdbc.update("INSERT INTO demo_workspaces (id, seed_version, status, expires_at) VALUES (gen_random_uuid(), ?, "
                + statusLiteral + ", " + expiresAtExpression + ")", seedVersion);
    }
}
