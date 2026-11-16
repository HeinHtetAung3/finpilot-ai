package com.finpilot.demo.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.finpilot.support.PostgresIntegrationTest;

/**
 * Flyway V6: the seed-version catalogue and the FK from {@code demo_workspaces}. Writes with plain SQL so the
 * database rules are tested without the services that normally keep data valid.
 */
@PostgresIntegrationTest
class SeedVersionCatalogIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void catalogueHasGapFreeVersionsUpToTheCurrentSeed() {
        List<Integer> versions = jdbc.queryForList(
                "SELECT seed_version FROM demo_seed_versions ORDER BY seed_version", Integer.class);

        // Bumping WorkspaceSeedService.SEED_VERSION without a catalogue migration fails here (and at demo start).
        assertThat(versions).last().isEqualTo(WorkspaceSeedService.SEED_VERSION);
        assertThat(versions).containsExactlyElementsOf(
                IntStream.rangeClosed(1, WorkspaceSeedService.SEED_VERSION).boxed().toList());
    }

    @Test
    void aWorkspaceCannotReferenceAnUnknownSeedVersion() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO demo_workspaces (id, seed_version, status, expires_at)"
                + " VALUES (gen_random_uuid(), 999, 'ACTIVE', now() + interval '1 hour')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_demo_workspaces_seed_version");
    }

    @Test
    void aSeedVersionInUseCannotBeRemoved() {
        UUID workspace = UUID.randomUUID();
        jdbc.update("INSERT INTO demo_workspaces (id, seed_version, status, expires_at)"
                + " VALUES (?, 1, 'ACTIVE', now() + interval '1 hour')", workspace);
        try {
            assertThatThrownBy(() -> jdbc.update("DELETE FROM demo_seed_versions WHERE seed_version = 1"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("fk_demo_workspaces_seed_version");
        }
        finally {
            jdbc.update("DELETE FROM demo_workspaces WHERE id = ?", workspace);
        }
    }

    @Test
    void theForeignKeyIsValidated() {
        // NOT VALID would leave old rows unchecked; V6 validates it in the same migration.
        Boolean validated = jdbc.queryForObject(
                "SELECT convalidated FROM pg_constraint WHERE conname = 'fk_demo_workspaces_seed_version'", Boolean.class);
        assertThat(validated).isTrue();
    }
}
