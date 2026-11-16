package com.finpilot.isolation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.isolation.TwoWorkspaces;
import com.finpilot.support.isolation.WorkspaceStateDigest;

/**
 * Isolation rules checked on the <b>database schema itself</b> (from PostgreSQL's catalog), so every future
 * migration is covered without touching this test:
 * <ol>
 *   <li>each workspace-owned table references {@code demo_workspaces} with ON DELETE CASCADE;</li>
 *   <li>each foreign key to another workspace-owned table includes {@code workspace_id} (composite key), so rows of
 *       different workspaces can never be linked;</li>
 *   <li>each workspace-owned table has an index starting with {@code workspace_id}.</li>
 * </ol>
 * Plus direct-SQL proofs that PostgreSQL rejects cross-workspace links (security-design §12.1 I-7).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class SchemaIsolationIT {

    /** Tables allowed to keep rows after their workspace is deleted (docs/database-design.md §3.19). */
    private static final Set<String> SET_NULL_ON_WORKSPACE_DELETE = Set.of("ai_usage_records");

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private record ForeignKey(String table, String name, String referencedTable, List<String> columns,
            String onDelete) {
    }

    @Test
    void everyWorkspaceOwnedTableFollowsTheIsolationRules() {
        List<String> owned = WorkspaceStateDigest.workspaceOwnedTables(jdbc);
        assertThat(owned).as("workspace-owned tables discovered from the catalog")
                .contains("demo_actors", "demo_actor_roles", "demo_sessions", "audit_logs",
                        "workspace_sequences", "idempotency_keys");

        List<String> violations = new ArrayList<>();
        for (String table : owned) {
            List<ForeignKey> fks = foreignKeys(table);

            boolean rootFk = fks.stream().anyMatch(fk -> fk.referencedTable().equals("demo_workspaces")
                    && fk.columns().equals(List.of("workspace_id"))
                    && fk.onDelete().equals(SET_NULL_ON_WORKSPACE_DELETE.contains(table) ? "n" : "c"));
            if (!rootFk) {
                violations.add(table + ": missing FK (workspace_id) → demo_workspaces with the required ON DELETE");
            }

            fks.stream()
                    .filter(fk -> owned.contains(fk.referencedTable()))
                    .filter(fk -> !fk.columns().contains("workspace_id"))
                    .forEach(fk -> violations.add(table + "." + fk.name() + " → " + fk.referencedTable()
                            + " is not composite with workspace_id " + fk.columns()));

            if (!hasIndexLeadingWithWorkspaceId(table)) {
                violations.add(table + ": no index starting with workspace_id");
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void postgresqlRejectsLinkingRowsOfDifferentWorkspaces() {
        TwoWorkspaces w = TwoWorkspaces.create(new DemoApiClient(port), jdbc);
        UUID victimActor = UUID.fromString(w.victim().actorIdWithTitle("Approver"));
        UUID attackerWs = w.attackerWorkspace();

        // A role row in B's workspace pointing at A's identity.
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO demo_actor_roles (actor_id, role, workspace_id) VALUES (?, 'AP_CLERK', ?)",
                victimActor, attackerWs))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_demo_actor_roles_actor");

        // An audit row in B's workspace claiming A's identity as the actor.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO audit_logs (id, workspace_id, actor_id, actor_display_name, actor_roles, action,
                                        entity_type, summary)
                VALUES (gen_random_uuid(), ?, ?, 'x', 'APPROVER', 'FORGED_EVENT', 'TEST', 'forged')""",
                attackerWs, victimActor))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_audit_logs_actor");

        // B's session pointed at A's identity.
        assertThatThrownBy(() -> jdbc.update("UPDATE demo_sessions SET active_actor_id = ? WHERE workspace_id = ?",
                victimActor, attackerWs))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_demo_sessions_active_actor");
    }

    @Test
    void deletingAWorkspaceRemovesExactlyItsOwnRows() {
        TwoWorkspaces w = TwoWorkspaces.create(new DemoApiClient(port), jdbc);
        var victimBefore = w.victimDigest();

        jdbc.update("DELETE FROM demo_workspaces WHERE id = ?", w.attackerWorkspace());

        assertThat(WorkspaceStateDigest.of(jdbc, w.attackerWorkspace()).values())
                .as("every owned table is empty for the deleted workspace")
                .allSatisfy(digest -> assertThat(digest).startsWith("0:"));
        assertThat(w.victimDigest()).isEqualTo(victimBefore);
    }

    private List<ForeignKey> foreignKeys(String table) {
        return jdbc.query("""
                SELECT c.conname, r.relname AS referenced, c.confdeltype::text AS on_delete,
                       ARRAY(SELECT a.attname::text FROM unnest(c.conkey) WITH ORDINALITY k(attnum, ord)
                               JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.attnum
                              ORDER BY k.ord) AS columns
                  FROM pg_constraint c
                  JOIN pg_class t ON t.oid = c.conrelid
                  JOIN pg_class r ON r.oid = c.confrelid
                  JOIN pg_namespace n ON n.oid = t.relnamespace
                 WHERE c.contype = 'f' AND n.nspname = 'public' AND t.relname = ?""",
                (rs, i) -> new ForeignKey(table, rs.getString("conname"), rs.getString("referenced"),
                        toList(rs.getArray("columns")), rs.getString("on_delete")),
                table);
    }

    private boolean hasIndexLeadingWithWorkspaceId(String table) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*)
                  FROM pg_index i
                  JOIN pg_class t ON t.oid = i.indrelid
                  JOIN pg_namespace n ON n.oid = t.relnamespace
                  JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = i.indkey[0]
                 WHERE n.nspname = 'public' AND t.relname = ? AND a.attname = 'workspace_id'""",
                Integer.class, table);
        return count != null && count > 0;
    }

    private static List<String> toList(Array array) throws SQLException {
        return Arrays.stream((Object[]) array.getArray()).map(Object::toString).toList();
    }
}
