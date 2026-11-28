package com.finpilot.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Invoice draft lifecycle against real PostgreSQL (business-workflows §3.4, api-design §3.6): seeded scenario drafts,
 * create/edit/discard with audit and history, shape validation versus matching's consistency rules, duplicate
 * warnings and the database's accepted-duplicate guarantee.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class InvoiceIT {

    private static final String INVOICES = "/api/v1/invoices";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;
    private DemoSession clerk;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        clerk = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, clerk.token());
    }

    // --- seed v5 ---

    @Test
    void seededScenarioDraftsAreListedWithStatedTotals() {
        JsonNode page = get(INVOICES).jsonBody();

        assertThat(page.get("items").findValuesAsString("reference"))
                .containsExactly("AP-000003", "AP-000002", "AP-000001", "AP-000005", "AP-000004", "AP-000007",
                        "AP-000006");
        JsonNode ap2 = page.get("items").get(1);
        assertThat(ap2.get("status").asString()).isEqualTo("DRAFT");
        assertThat(ap2.get("matchStatus").asString()).isEqualTo("EXCEPTION"); // seed v6 matched it once
        assertThat(ap2.get("totalAmount").asString()).isEqualTo("2142.00");
        assertThat(ap2.get("purchaseOrder").get("poNumber").asString()).isEqualTo("PO-000002");
        assertThat(ap2.get("supplier").get("supplierCode").asString()).isEqualTo("COPPER-02");

        JsonNode detail = get(INVOICES + "/" + invoiceId("AP-000003")).jsonBody();
        JsonNode line = detail.get("lines").get(0);
        assertThat(line.get("unitPrice").asString()).isEqualTo("105.0000");
        assertThat(line.get("lineAmount").asString()).isEqualTo("525.00");
        assertThat(line.get("purchaseOrderLine").get("lineNumber").asInt()).isEqualTo(1);
        assertThat(line.get("purchaseOrderLine").get("purchaseOrderId").asString()).isEqualTo(poId("PO-000003"));
        assertThat(detail.get("linesTotal").asString()).isEqualTo("525.00");
        assertThat(detail.get("subtotalAmount").asString()).isEqualTo("525.00");
        assertThat(detail.get("revision").asInt()).isEqualTo(1);
        assertThat(detail.get("source").asString()).isEqualTo("MANUAL");
    }

    // --- create ---

    @Test
    void createNumbersTheDraftComputesLineAmountsKeepsStatedTotalsAndAuditsIt() {
        Response created = send("POST", INVOICES, body(supplierId("HARBOR-01"), null, "inv-77 / A", "GBP",
                "100.00", "20.00", "121.00", line(null, "Paper", "3", "33.335"), null));

        assertThat(created.status()).isEqualTo(201);
        JsonNode invoice = created.jsonBody();
        assertThat(invoice.get("reference").asString()).isEqualTo("AP-000008"); // seed v8: AP-000001..7
        assertThat(invoice.get("invoiceNumber").asString()).isEqualTo("inv-77 / A");
        assertThat(invoice.get("lines").get(0).get("lineAmount").asString()).isEqualTo("100.01"); // HALF_UP
        assertThat(invoice.get("linesTotal").asString()).isEqualTo("100.01");
        // Stated amounts are stored as printed, even though 100.00 + 20.00 ≠ 121.00 (rule M9 reports it later).
        assertThat(invoice.get("totalAmount").asString()).isEqualTo("121.00");
        assertThat(invoice.get("purchaseOrder").isNull()).isTrue();
        assertThat(invoice.get("possibleDuplicates")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT supplier_invoice_number_normalized FROM invoices WHERE id = ?::uuid",
                String.class, invoice.get("id").asString())).isEqualTo("INV77A");
        assertThat(auditActions(invoice.get("id").asString())).containsExactly("INVOICE_CREATED");
    }

    @Test
    void consistencyBetweenSupplierOrderAndLinesIsLeftToMatching() {
        // Supplier HARBOR, PO of BLUEPEAK, a line of yet another PO, EUR against a USD order: all allowed on a draft
        // (D-F2) — matching flags each of them in Phase 7.
        Response created = send("POST", INVOICES, body(supplierId("HARBOR-01"), poId("PO-000004"), "MIX-1", "EUR",
                "1.00", "0.00", "1.00", line(lineId("PO-000002"), "Mixed", "1", "1"), null));

        assertThat(created.status()).isEqualTo(201);
        JsonNode poLine = created.jsonBody().get("lines").get(0).get("purchaseOrderLine");
        assertThat(poLine.get("purchaseOrderId").asString()).isEqualTo(poId("PO-000002"));
    }

    @Test
    void shapeErrorsAreReportedPerField() {
        String supplier = supplierId("HARBOR-01");

        Response invalid = send("POST", INVOICES, """
                {"supplierId":"%s","invoiceNumber":"-/-","invoiceDate":"2026-03-10","dueDate":"2026-03-01",
                 "currency":"CHF","subtotalAmount":"-1","taxAmount":"1.001","totalAmount":"1",
                 "lines":[{"description":"","quantity":"0","unitPrice":"1.00001"}]}""".formatted(supplier));

        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.jsonBody().get("errors").findValuesAsString("field")).contains("invoiceNumber",
                "dueAfterInvoiceDate", "currency", "subtotalAmount", "taxAmount", "lines[0].description",
                "lines[0].quantity", "lines[0].unitPrice");
        assertThat(send("POST", INVOICES, body(supplier, null, "N-1", "GBP", "1", "0", "1", "", null)).status())
                .as("at least one line").isEqualTo(400);
        // Clients never send server-owned fields.
        assertThat(code(send("POST", INVOICES, body(supplier, null, "N-1", "GBP", "1", "0", "1",
                line(null, "X", "1", "1").replace("}", ",\"lineAmount\":\"1.00\"}"), null))))
                .isEqualTo("MALFORMED_REQUEST");
        assertThat(code(send("POST", INVOICES, body(supplier, null, "N-1", "GBP", "1", "0", "1",
                line(null, "X", "1", "1"), null).replace("{\"supplierId\"", "{\"reference\":\"AP-999999\",\"supplierId\""))))
                .isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void referencesMustExistInTheWorkspaceAndTheSupplierMustBeActive() {
        Response inactive = send("POST", INVOICES, body(supplierId("ORBIT-04"), null, "N-2", "USD", "1", "0", "1",
                line(null, "X", "1", "1"), null));
        assertThat(inactive.status()).isEqualTo(422);
        assertThat(code(inactive)).isEqualTo("SUPPLIER_INACTIVE");

        Response unknown = send("POST", INVOICES, body(supplierId("HARBOR-01"), UUID.randomUUID().toString(), "N-3",
                "GBP", "1", "0", "1", line(UUID.randomUUID().toString(), "X", "1", "1"), null));
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(code(unknown)).isEqualTo("REFERENCE_NOT_FOUND");
        assertThat(unknown.jsonBody().get("errors").findValuesAsString("field"))
                .containsExactly("purchaseOrderId", "lines[0].purchaseOrderItemId");
    }

    // --- duplicates ---

    @Test
    void draftsWithTheSameNormalisedNumberAreFlaggedAsPossibleDuplicates() {
        String ap1 = invoiceId("AP-000001"); // BLUEPEAK-03, "BP-2026-0411"

        JsonNode copy = send("POST", INVOICES, body(supplierId("BLUEPEAK-03"), null, "bp 2026 0411", "USD",
                "1", "0", "1", line(null, "X", "1", "1"), null)).jsonBody();

        assertThat(copy.get("possibleDuplicates").findValuesAsString("reference")).containsExactly("AP-000001");
        assertThat(copy.get("possibleDuplicates").get(0).get("status").asString()).isEqualTo("DRAFT");
        assertThat(get(INVOICES + "/" + ap1).jsonBody().get("possibleDuplicates").findValuesAsString("reference"))
                .containsExactly("AP-000008");
        // Same number at another supplier is not a duplicate.
        JsonNode other = send("POST", INVOICES, body(supplierId("HARBOR-01"), null, "BP-2026-0411", "GBP",
                "1", "0", "1", line(null, "X", "1", "1"), null)).jsonBody();
        assertThat(other.get("possibleDuplicates")).isEmpty();
        // Rejected invoices do not count (a corrected resubmission may reuse the number).
        jdbc.update("UPDATE invoices SET status = 'REJECTED' WHERE id = ?::uuid", ap1);
        assertThat(get(INVOICES + "/" + copy.get("id").asString()).jsonBody().get("possibleDuplicates")).isEmpty();
    }

    @Test
    void theDatabaseAllowsDuplicateDraftsButNeverTwoAcceptedInvoices() {
        String ap1 = invoiceId("AP-000001");
        String copy = send("POST", INVOICES, body(supplierId("BLUEPEAK-03"), null, "BP 2026 0411", "USD", "1", "0",
                "1", line(null, "X", "1", "1"), null)).jsonBody().get("id").asString();

        jdbc.update("UPDATE invoices SET status = 'PENDING_APPROVAL' WHERE id = ?::uuid", ap1);
        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET status = 'APPROVED' WHERE id = ?::uuid", copy))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_invoices_accepted_number");
    }

    @Test
    void theDatabaseGuardsAmountsAndPaymentReadyConsistency() {
        String ap1 = invoiceId("AP-000001");

        assertThatThrownBy(() -> jdbc.update("UPDATE invoice_items SET line_amount = line_amount + 0.01"
                + " WHERE invoice_id = ?::uuid", ap1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_invoice_items_line_amount");
        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET status = 'PAYMENT_READY' WHERE id = ?::uuid", ap1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_invoices_payment_ready");
        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET supplier_invoice_number_normalized = 'bp-1'"
                + " WHERE id = ?::uuid", ap1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_invoices_number_normalized");
    }

    // --- edit, discard, history ---

    @Test
    void concurrentSavesFromTheSameVersionHaveExactlyOneWinner() throws Exception {
        String id = invoiceId("AP-000002");
        String supplier = supplierId("COPPER-02");
        String po = poId("PO-000002");
        String poLine = lineId("PO-000002");
        int writers = 8;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(writers);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<Response>> results = new java.util.ArrayList<>();
            for (int i = 0; i < writers; i++) {
                // Different content each, all from version 1: none of them is a no-op.
                String quantity = String.valueOf(i + 1);
                String amount = new java.math.BigDecimal(quantity).multiply(new java.math.BigDecimal("180"))
                        .setScale(2).toPlainString();
                String json = body(supplier, po, "CF-88231", "EUR", amount, "0.00", amount,
                        line(poLine, "Pallet transport", quantity, "180"), 1L);
                results.add(pool.submit(() -> {
                    start.await();
                    return send("PUT", INVOICES + "/" + id, json);
                }));
            }
            start.countDown();
            List<Response> responses = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<Response> result : results) {
                responses.add(result.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }

            assertThat(responses).filteredOn(r -> r.status() == 200).hasSize(1);
            assertThat(responses).filteredOn(r -> r.status() == 409)
                    .hasSize(writers - 1).allSatisfy(r -> assertThat(code(r)).isEqualTo("VERSION_CONFLICT"));
        }
        finally {
            pool.shutdownNow();
        }
        JsonNode current = get(INVOICES + "/" + id).jsonBody();
        assertThat(current.get("version").asLong()).isEqualTo(2);
        assertThat(get(INVOICES + "/" + id + "/history").jsonBody().findValuesAsString("action"))
                .containsExactly("INVOICE_UPDATED");
    }

    @Test
    void draftsAreReplacedWithVersionProtectionAndTheHistoryShowsEveryChange() {
        String id = invoiceId("AP-000002");
        String supplier = supplierId("COPPER-02");
        String po = poId("PO-000002");
        String updatedBody = body(supplier, po, "CF-88231", "EUR", "1080.00", "205.20", "1285.20",
                line(lineId("PO-000002"), "Pallet transport", "6", "180"), 1L); // seed v6 matched it: version 1

        Response updated = send("PUT", INVOICES + "/" + id, updatedBody);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.jsonBody().get("version").asLong()).isEqualTo(2);
        assertThat(updated.jsonBody().get("matchStatus").asString()).isEqualTo("OUTDATED"); // WF-35
        assertThat(updated.jsonBody().get("linesTotal").asString()).isEqualTo("1080.00");

        Response stale = send("PUT", INVOICES + "/" + id, updatedBody);
        assertThat(stale.status()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("VERSION_CONFLICT");
        // Same content again with the current version: nothing changes, nothing is audited.
        assertThat(send("PUT", INVOICES + "/" + id, updatedBody.replace("\"version\":1", "\"version\":2"))
                .jsonBody().get("version").asLong()).isEqualTo(2);

        JsonNode history = get(INVOICES + "/" + id + "/history").jsonBody();
        assertThat(history.findValuesAsString("action")).containsExactly("INVOICE_UPDATED");
        JsonNode changes = history.get(0).get("changes");
        assertThat(changes.get("subtotalAmount").get("from").asString()).isEqualTo("1800.00");
        assertThat(changes.get("subtotalAmount").get("to").asString()).isEqualTo("1080.00");
        assertThat(changes.get("linesTotal").get("to").asString()).isEqualTo("1080.00");
        assertThat(history.get(0).get("actorDisplayName").asString()).isEqualTo("Jordan Lee");
    }

    @Test
    void draftsCanBeDiscardedAndNonDraftsAreFrozen() {
        String id = send("POST", INVOICES, body(supplierId("HARBOR-01"), null, "TMP-1", "GBP", "1", "0", "1",
                line(null, "X", "1", "1"), null)).jsonBody().get("id").asString();

        assertThat(send("DELETE", INVOICES + "/" + id, null).status()).isEqualTo(204);
        assertThat(get(INVOICES + "/" + id).status()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice_items WHERE invoice_id = ?::uuid",
                Integer.class, id)).isZero();
        assertThat(auditActions(id)).containsExactly("INVOICE_CREATED", "INVOICE_DRAFT_DISCARDED");

        String submitted = invoiceId("AP-000001");
        jdbc.update("UPDATE invoices SET status = 'PENDING_APPROVAL' WHERE id = ?::uuid", submitted);
        assertThat(code(send("PUT", INVOICES + "/" + submitted, body(supplierId("BLUEPEAK-03"), null, "BP-2026-0411",
                "USD", "1", "0", "1", line(null, "X", "1", "1"), 0L)))).isEqualTo("INVALID_STATE");
        assertThat(code(send("DELETE", INVOICES + "/" + submitted, null))).isEqualTo("INVALID_STATE");
    }

    @Test
    void listFilters() {
        assertThat(references("?status=DRAFT")).containsExactly("AP-000003", "AP-000002", "AP-000001");
        assertThat(references("?status=PENDING_APPROVAL")).containsExactly("AP-000005", "AP-000004");
        assertThat(references("?status=APPROVED")).isEmpty();
        assertThat(references("?matchStatus=EXCEPTION&supplierId=" + supplierId("BLUEPEAK-03")))
                .containsExactly("AP-000003");
        assertThat(references("?matchStatus=MATCHED"))
                .containsExactly("AP-000001", "AP-000005", "AP-000004", "AP-000007", "AP-000006");
        assertThat(references("?status=PAYMENT_READY")).containsExactly("AP-000006");
        assertThat(references("?status=REJECTED")).containsExactly("AP-000007");
        assertThat(references("?matchStatus=NOT_RUN")).isEmpty();
        assertThat(references("?q=cf-882")).as("supplier number").containsExactly("AP-000002");
        assertThat(references("?q=000003")).as("reference").containsExactly("AP-000003");
        assertThat(references("?sort=reference,asc&size=2")).containsExactly("AP-000001", "AP-000002");
        assertThat(code(get(INVOICES + "?status=PAID"))).isEqualTo("INVALID_FILTER");
        assertThat(code(get(INVOICES + "?matchStatus=GOOD"))).isEqualTo("INVALID_FILTER");
    }

    @Test
    void approverCanReadButNotChangeInvoices() {
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));
        String id = invoiceId("AP-000001");

        assertThat(api.send("GET", INVOICES + "/" + id, approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("GET", INVOICES + "/" + id + "/history", approver.token(), null, null).status())
                .isEqualTo(200);
        assertThat(api.send("POST", INVOICES, approver.token(), approver.csrfToken(), body(supplierId("HARBOR-01"),
                null, "N-9", "GBP", "1", "0", "1", line(null, "X", "1", "1"), null)).status()).isEqualTo(403);
        assertThat(api.send("DELETE", INVOICES + "/" + id, approver.token(), approver.csrfToken(), null).status())
                .isEqualTo(403);
    }

    // --- helpers ---

    private static String line(String purchaseOrderItemId, String description, String quantity, String unitPrice) {
        return "{\"purchaseOrderItemId\":" + (purchaseOrderItemId == null ? "null" : "\"" + purchaseOrderItemId + "\"")
                + ",\"description\":\"" + description + "\",\"quantity\":\"" + quantity + "\",\"unitPrice\":\""
                + unitPrice + "\"}";
    }

    private static String body(String supplierId, String purchaseOrderId, String number, String currency,
            String subtotal, String tax, String total, String lines, Long version) {
        return """
                {"supplierId":"%s","purchaseOrderId":%s,"invoiceNumber":"%s","invoiceDate":"2026-03-01",
                 "dueDate":"2026-03-31","currency":"%s","subtotalAmount":"%s","taxAmount":"%s","totalAmount":"%s",
                 %s"lines":[%s]}"""
                .formatted(supplierId, purchaseOrderId == null ? "null" : "\"" + purchaseOrderId + "\"", number,
                        currency, subtotal, tax, total, version == null ? "" : "\"version\":" + version + ",", lines);
    }

    private Response send(String method, String path, String json) {
        return api.send(method, path, clerk.token(), clerk.csrfToken(), json);
    }

    private Response get(String path) {
        return api.send("GET", path, clerk.token(), null, null);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }

    private List<String> references(String query) {
        return get(INVOICES + query).jsonBody().get("items").findValuesAsString("reference");
    }

    private String invoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspace, reference);
    }

    private String poId(String number) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspace, number);
    }

    private String lineId(String poNumber) {
        return jdbc.queryForObject("""
                SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p ON p.id = i.purchase_order_id
                 WHERE p.workspace_id = ? AND p.po_number = ? ORDER BY i.line_number LIMIT 1""",
                String.class, workspace, poNumber);
    }

    private String supplierId(String code) {
        return jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?",
                String.class, workspace, code);
    }

    private List<String> auditActions(String entityId) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_type = 'INVOICE'"
                + " AND entity_id = ?::uuid ORDER BY occurred_at, seq", String.class, entityId);
    }
}
