package com.finpilot.support.isolation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;

/**
 * Two independent demo visitors: <b>A</b> (the victim, whose data must never change) and <b>B</b> (the attacker,
 * who knows A's identifiers). Created through the real API, exactly as browsers would.
 */
public final class TwoWorkspaces {

    private final DemoApiClient api;
    private final JdbcTemplate jdbc;
    private final DemoSession a;
    private final DemoSession b;
    private final UUID workspaceA;
    private final UUID workspaceB;

    private TwoWorkspaces(DemoApiClient api, JdbcTemplate jdbc) {
        this.api = api;
        this.jdbc = jdbc;
        this.a = api.startDemo();
        this.b = api.startDemo();
        this.workspaceA = TestSessions.workspaceOf(jdbc, a.token());
        this.workspaceB = TestSessions.workspaceOf(jdbc, b.token());
        // A owns one uploaded document, so document endpoints can be attacked (and are part of A's digest).
        String invoice = victimInvoiceId("AP-000001");
        int status = api.upload("/api/v1/invoices/" + invoice + "/documents", a.token(), a.csrfToken(),
                "victim-invoice.pdf", "application/pdf", VICTIM_PDF).status();
        if (status != 201) {
            throw new IllegalStateException("Victim document upload failed: " + status);
        }
        // ... and one matching run, so matching results can be attacked too.
        int matched = api.send("POST", "/api/v1/invoices/" + invoice + "/match", a.token(), a.csrfToken(), null)
                .status();
        if (matched != 200) {
            throw new IllegalStateException("Victim matching run failed: " + matched);
        }
        // ... and one reading that waits for review.
        int read = api.send("POST", "/api/v1/extractions/samples/docking-stations", a.token(), a.csrfToken(), null)
                .status();
        if (read != 201) {
            throw new IllegalStateException("Victim extraction failed: " + read);
        }
    }

    /** A minimal synthetic PDF (magic bytes are all the server checks). */
    public static final byte[] VICTIM_PDF = "%PDF-1.4\n% FinPilot synthetic isolation document\n%%EOF\n"
            .getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    public static TwoWorkspaces create(DemoApiClient api, JdbcTemplate jdbc) {
        return new TwoWorkspaces(api, jdbc);
    }

    public DemoApiClient api() {
        return api;
    }

    public DemoSession victim() {
        return a;
    }

    public DemoSession attacker() {
        return b;
    }

    public UUID victimWorkspace() {
        return workspaceA;
    }

    public UUID attackerWorkspace() {
        return workspaceB;
    }

    /**
     * Every identifier A owns that B could have learned (shared link, screenshot, guess): the workspace id plus the
     * {@code id} of every row in every workspace-owned table, read from PostgreSQL so new modules are covered
     * automatically.
     */
    public List<String> victimIds() {
        List<String> ids = new ArrayList<>();
        ids.add(workspaceA.toString());
        List<String> tablesWithId = jdbc.queryForList("""
                SELECT c.table_name FROM information_schema.columns c
                 WHERE c.table_schema = 'public' AND c.column_name = 'id'
                   AND c.table_name IN (SELECT table_name FROM information_schema.columns
                                         WHERE table_schema = 'public' AND column_name = 'workspace_id')""",
                String.class);
        for (String table : tablesWithId) {
            ids.addAll(jdbc.queryForList("SELECT id::text FROM \"" + table + "\" WHERE workspace_id = ?",
                    String.class, workspaceA));
        }
        return ids;
    }

    /** Id of one of A's seeded suppliers, e.g. {@code HARBOR-01} (active) or {@code ORBIT-04} (inactive). */
    public String victimSupplierId(String supplierCode) {
        return jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?",
                String.class, workspaceA, supplierCode);
    }

    /** Id of one of A's seeded purchase orders, e.g. {@code PO-000001} (issued) or {@code PO-000005} (draft). */
    public String victimPurchaseOrderId(String poNumber) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspaceA, poNumber);
    }

    /** Id of the first line of one of A's seeded purchase orders. */
    public String victimPurchaseOrderLineId(String poNumber) {
        return jdbc.queryForObject("""
                SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p ON p.id = i.purchase_order_id
                 WHERE p.workspace_id = ? AND p.po_number = ? ORDER BY i.line_number LIMIT 1""",
                String.class, workspaceA, poNumber);
    }

    /** Id of one of A's seeded goods receipts, e.g. {@code GR-000002}. */
    public String victimReceiptId(String receiptNumber) {
        return jdbc.queryForObject("SELECT id::text FROM goods_receipts WHERE workspace_id = ? AND receipt_number = ?",
                String.class, workspaceA, receiptNumber);
    }

    /** Id of one of A's seeded draft invoices, e.g. {@code AP-000001}. */
    public String victimInvoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspaceA, reference);
    }

    /** Id of one of A's open exceptions (seed v6 opens them on AP-000002 and AP-000003). */
    public String victimExceptionId() {
        return jdbc.queryForObject("SELECT id::text FROM ap_exceptions WHERE workspace_id = ? AND status = 'OPEN'"
                + " ORDER BY code LIMIT 1", String.class, workspaceA);
    }

    /** Id of A's matching run (on AP-000001). */
    public String victimMatchingRunId() {
        return jdbc.queryForObject("SELECT id::text FROM matching_runs WHERE workspace_id = ? LIMIT 1",
                String.class, workspaceA);
    }

    /** Id of A's pending approval request on the given invoice (seed v7: AP-000004 and AP-000005). */
    public String victimApprovalRequestId(String reference) {
        return jdbc.queryForObject("SELECT r.id::text FROM approval_requests r JOIN invoices i ON i.id = r.invoice_id"
                + " WHERE r.workspace_id = ? AND i.reference = ?", String.class, workspaceA, reference);
    }

    /** Id of A's reading that waits for review. */
    public String victimExtractionId() {
        return jdbc.queryForObject("SELECT id::text FROM ai_extraction_runs WHERE workspace_id = ? LIMIT 1",
                String.class, workspaceA);
    }

    /** Starts a reading of B's own and returns its id. */
    public String attackerExtractionId() {
        return api.send("POST", "/api/v1/extractions/samples/docking-stations", attacker().token(),
                attacker().csrfToken(), null).jsonBody().get("id").asString();
    }

    /** Id of A's uploaded document (on AP-000001). */
    public String victimDocumentId() {
        return jdbc.queryForObject("SELECT id::text FROM invoice_documents WHERE workspace_id = ? LIMIT 1",
                String.class, workspaceA);
    }

    /** Id of one of B's own seeded draft invoices. */
    public String attackerInvoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspaceB, reference);
    }

    /** Id of one of B's own seeded purchase orders. */
    public String attackerPurchaseOrderId(String poNumber) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspaceB, poNumber);
    }

    /** Id of the first line of one of B's own seeded purchase orders. */
    public String attackerPurchaseOrderLineId(String poNumber) {
        return jdbc.queryForObject("""
                SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p ON p.id = i.purchase_order_id
                 WHERE p.workspace_id = ? AND p.po_number = ? ORDER BY i.line_number LIMIT 1""",
                String.class, workspaceB, poNumber);
    }

    /** Id of one of B's own seeded suppliers (for requests that must otherwise be valid). */
    public String attackerSupplierId(String supplierCode) {
        return jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?",
                String.class, workspaceB, supplierCode);
    }

    public Map<String, String> victimDigest() {
        return WorkspaceStateDigest.of(jdbc, workspaceA);
    }
}
