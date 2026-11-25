package com.finpilot.support.isolation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Fingerprint of <b>everything</b> a workspace owns: for every table with a {@code workspace_id} column (discovered
 * from PostgreSQL's catalog, so new tables are covered automatically) the row count and an MD5 over the full row
 * contents, plus the workspace row itself.
 *
 * <p>Isolation tests take a digest of victim workspace A, let visitor B attack, and require an identical digest
 * afterwards — any insert, update or delete in A, however indirect, makes the test fail.
 */
public final class WorkspaceStateDigest {

    private static final String OWNED_TABLES = """
            SELECT table_name FROM information_schema.columns
             WHERE table_schema = 'public' AND column_name = 'workspace_id'
             ORDER BY table_name""";

    private WorkspaceStateDigest() {
    }

    public static List<String> workspaceOwnedTables(JdbcTemplate jdbc) {
        return jdbc.queryForList(OWNED_TABLES, String.class);
    }

    /** Ordered map: table name → "rowCount:md5", plus {@code demo_workspaces} for the root row. */
    public static Map<String, String> of(JdbcTemplate jdbc, UUID workspaceId) {
        Map<String, String> digest = new LinkedHashMap<>();
        digest.put("demo_workspaces", rowDigest(jdbc, "demo_workspaces", "id", workspaceId));
        for (String table : workspaceOwnedTables(jdbc)) {
            digest.put(table, rowDigest(jdbc, table, "workspace_id", workspaceId));
        }
        return digest;
    }

    /**
     * The workspace's content <b>without</b> values that legitimately differ between two workspaces created from the
     * same seed: ids ({@code uuid}), instants ({@code timestamptz}) and hashes ({@code bytea}). Used to prove seeding is
     * deterministic. Table → sorted rows (as text).
     */
    public static Map<String, List<String>> comparableContent(JdbcTemplate jdbc, UUID workspaceId) {
        Map<String, List<String>> content = new LinkedHashMap<>();
        content.put("demo_workspaces", comparableRows(jdbc, "demo_workspaces", "id", workspaceId));
        for (String table : workspaceOwnedTables(jdbc)) {
            content.put(table, comparableRows(jdbc, table, "workspace_id", workspaceId));
        }
        return content;
    }

    /** All text-like values (text, varchar, jsonb) the workspace stores, for content scans such as e-mail checks. */
    public static List<String> textValues(JdbcTemplate jdbc, UUID workspaceId) {
        List<String> values = new java.util.ArrayList<>();
        for (String table : workspaceOwnedTables(jdbc)) {
            List<String> columns = jdbc.queryForList("""
                    SELECT column_name FROM information_schema.columns
                     WHERE table_schema = 'public' AND table_name = ?
                       AND data_type IN ('text', 'character varying', 'jsonb')""", String.class, table);
            for (String column : columns) {
                values.addAll(jdbc.queryForList("SELECT \"" + column + "\"::text FROM \"" + table
                        + "\" WHERE workspace_id = ? AND \"" + column + "\" IS NOT NULL", String.class, workspaceId));
            }
        }
        return values;
    }

    private static List<String> comparableRows(JdbcTemplate jdbc, String table, String column, UUID workspaceId) {
        List<String> columns = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = 'public' AND table_name = ?
                   AND data_type NOT IN ('uuid', 'timestamp with time zone', 'bytea')
                   AND is_identity = 'NO'
                 ORDER BY ordinal_position""", String.class, table);
        if (columns.isEmpty()) {
            return List.of("rows=" + jdbc.queryForObject("SELECT count(*) FROM \"" + table + "\" WHERE \"" + column
                    + "\" = ?", Integer.class, workspaceId));
        }
        String projection = String.join(" || '|' || ",
                columns.stream().map(c -> "coalesce(\"" + c + "\"::text, '∅')").toList());
        return jdbc.queryForList("SELECT " + projection + " FROM \"" + table + "\" WHERE \"" + column + "\" = ?"
                + " ORDER BY 1", String.class, workspaceId);
    }

    private static String rowDigest(JdbcTemplate jdbc, String table, String column, UUID workspaceId) {
        // Table and column names come from PostgreSQL's own catalog (or constants), never from request data.
        String sql = "SELECT count(*) || ':' || md5(coalesce(string_agg(t::text, '|' ORDER BY t::text), ''))"
                + " FROM \"" + table + "\" t WHERE \"" + column + "\" = ?";
        return jdbc.queryForObject(sql, String.class, workspaceId);
    }
}
