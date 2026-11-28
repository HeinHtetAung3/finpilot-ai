package com.finpilot.goodsreceipt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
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
 * Goods receipts against real PostgreSQL (business-workflows §3.3, WF-20..WF-23): seeded progress, partial and
 * completing receipts with PO status changes, over-receipt as a whole-receipt rejection, idempotent retries, the
 * database's immutability and same-parent guarantees, and the PO row lock under concurrent posting.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class GoodsReceiptIT {

    private static final String POS = "/api/v1/purchase-orders";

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

    // --- seed v4 ---

    @Test
    void seededReceiptsDriveOrderStatusAndProgress() {
        assertThat(status("PO-000001")).isEqualTo("RECEIVED");
        assertThat(status("PO-000002")).isEqualTo("PARTIALLY_RECEIVED");
        assertThat(status("PO-000003")).isEqualTo("RECEIVED");
        assertThat(status("PO-000004")).isEqualTo("RECEIVED");
        assertThat(status("PO-000005")).isEqualTo("DRAFT");

        JsonNode progress = get(POS + "/" + poId("PO-000002") + "/receipts").jsonBody();
        assertThat(progress.get("status").asString()).isEqualTo("PARTIALLY_RECEIVED");
        JsonNode line = progress.get("lines").get(0);
        assertThat(line.get("quantityOrdered").asString()).isEqualTo("10.000");
        assertThat(line.get("quantityReceived").asString()).isEqualTo("6.000");
        assertThat(line.get("quantityRemaining").asString()).isEqualTo("4.000");
        assertThat(progress.get("receipts").findValuesAsString("receiptNumber")).containsExactly("GR-000002");
    }

    // --- posting ---

    @Test
    void partialThenCompletingReceiptUpdatesTheOrderAndIsAudited() {
        String po = poId("PO-000002");

        Response first = post(po, receipt(today(), line(po, 1, "3")), "key-partial-1");
        assertThat(first.status()).isEqualTo(201);
        JsonNode receipt = first.jsonBody();
        assertThat(receipt.get("receiptNumber").asString()).isEqualTo("GR-000006"); // seed v8: GR-000001..5
        assertThat(receipt.get("lines").get(0).get("quantityReceived").asString()).isEqualTo("3.000");
        assertThat(status("PO-000002")).isEqualTo("PARTIALLY_RECEIVED");

        assertThat(post(po, receipt(today(), line(po, 1, "1")), "key-partial-2").status()).isEqualTo(201);
        assertThat(status("PO-000002")).isEqualTo("RECEIVED");

        assertThat(jdbc.queryForList("""
                SELECT action || ':' || coalesce(changes::text, '') FROM audit_logs
                 WHERE workspace_id = ? AND entity_type = 'GOODS_RECEIPT' AND actor_id IS NOT NULL
                 ORDER BY occurred_at, seq""", String.class, workspace))
                .hasSize(2)
                .first().asString().startsWith("GOODS_RECEIVED:").doesNotContain("purchaseOrderStatus");
        assertThat(jdbc.queryForObject("""
                SELECT changes::text FROM audit_logs WHERE workspace_id = ? AND entity_label = 'GR-000007'""",
                String.class, workspace))
                .contains("purchaseOrderStatus").contains("PARTIALLY_RECEIVED").contains("RECEIVED");
    }

    @Test
    void aFirstReceiptMovesAnIssuedOrderOutOfIssued() {
        String po = issuedOrderOfTwoLines();

        assertThat(post(po, receipt(today(), line(po, 1, "2")), "key-issued-1").status()).isEqualTo(201);
        assertThat(statusById(po)).isEqualTo("PARTIALLY_RECEIVED");
        assertThat(post(po, receipt(today(), line(po, 1, "3") + "," + line(po, 2, "1")), "key-issued-2").status())
                .isEqualTo(201);
        assertThat(statusById(po)).isEqualTo("RECEIVED");
    }

    @Test
    void overReceiptRejectsTheWholeReceiptWithPerLineErrors() {
        String po = issuedOrderOfTwoLines(); // line 1: 5 EA, line 2: 1 EA
        int receiptsBefore = receiptCount();

        Response over = post(po, receipt(today(), line(po, 1, "2") + "," + line(po, 2, "1.001")), "key-over-1");

        assertThat(over.status()).isEqualTo(422);
        assertThat(code(over)).isEqualTo("OVER_RECEIPT");
        JsonNode errors = over.jsonBody().get("errors");
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("field").asString()).isEqualTo("lines[1].quantity");
        assertThat(errors.get(0).get("message").asString()).contains("at most 1.000 more");
        assertThat(receiptCount()).as("nothing posted, not even line 1").isEqualTo(receiptsBefore);
        assertThat(statusById(po)).isEqualTo("ISSUED");
    }

    @Test
    void ordersThatAreNotOpenForReceiptAreRejected() {
        String draft = poId("PO-000005");
        String received = poId("PO-000001");

        assertThat(code(post(draft, receipt(today(), line(draft, 1, "1")), "key-state-1"))).isEqualTo("INVALID_STATE");
        assertThat(code(post(received, receipt(today(), line(received, 1, "1")), "key-state-2")))
                .isEqualTo("INVALID_STATE");

        String partial = poId("PO-000002");
        send("POST", POS + "/" + partial + "/close", "{\"reason\":\"Carrier cannot deliver the rest\"}", Map.of());
        assertThat(code(post(partial, receipt(today(), line(partial, 1, "1")), "key-state-3")))
                .isEqualTo("INVALID_STATE");
    }

    @Test
    void receivedDateMustLieBetweenOrderDateAndToday() {
        String po = poId("PO-000002"); // ordered 25 days ago

        Response early = post(po, receipt(today().minusDays(40), line(po, 1, "1")), "key-date-1");
        assertThat(early.status()).isEqualTo(422);
        assertThat(code(early)).isEqualTo("INVALID_RECEIVED_DATE");
        assertThat(early.jsonBody().get("errors").get(0).get("field").asString()).isEqualTo("receivedDate");

        assertThat(code(post(po, receipt(today().plusDays(3), line(po, 1, "1")), "key-date-2")))
                .isEqualTo("INVALID_RECEIVED_DATE");
        // One day ahead is accepted: a visitor east of UTC may already be on the next day.
        assertThat(post(po, receipt(today().plusDays(1), line(po, 1, "1")), "key-date-3").status()).isEqualTo(201);
    }

    @Test
    void invalidRequestsAreRejectedBeforeAnythingIsPosted() {
        String po = poId("PO-000002");
        String otherOrdersLine = lineId(poId("PO-000003"), 1);

        Response duplicate = post(po, receipt(today(), line(po, 1, "1") + "," + line(po, 1, "1")), "key-bad-1");
        assertThat(duplicate.status()).isEqualTo(400);
        assertThat(duplicate.body()).contains("noDuplicateLines");

        Response zero = post(po, receipt(today(), line(po, 1, "0")), "key-bad-2");
        assertThat(zero.status()).isEqualTo(400);
        assertThat(zero.body()).contains("lines[0].quantity");

        Response tooPrecise = post(po, receipt(today(), line(po, 1, "1.0001")), "key-bad-3");
        assertThat(tooPrecise.status()).isEqualTo(400);

        Response foreignLine = post(po, receipt(today(),
                "{\"purchaseOrderItemId\":\"" + otherOrdersLine + "\",\"quantity\":\"1\"}"), "key-bad-4");
        assertThat(foreignLine.status()).isEqualTo(422);
        assertThat(code(foreignLine)).isEqualTo("REFERENCE_NOT_FOUND");
        assertThat(foreignLine.jsonBody().get("errors").get(0).get("field").asString())
                .isEqualTo("lines[0].purchaseOrderItemId");

        assertThat(post(po + "x", receipt(today(), line(po, 1, "1")), "key-bad-5").status()).isEqualTo(400);
        assertThat(post(UUID.randomUUID().toString(), receipt(today(), line(po, 1, "1")), "key-bad-6").status())
                .isEqualTo(404);
    }

    // --- idempotency ---

    @Test
    void retriesWithTheSameKeyReturnTheSameReceiptAndPostNothingNew() {
        String po = poId("PO-000002");
        String body = receipt(today(), line(po, 1, "2"));

        Response first = post(po, body, "retry-key-0001");
        Response retry = post(po, body, "retry-key-0001");

        assertThat(first.status()).isEqualTo(201);
        assertThat(retry.status()).isEqualTo(201);
        assertThat(retry.jsonBody().get("id").asString()).isEqualTo(first.jsonBody().get("id").asString());
        assertThat(received(po)).isEqualTo("8.000");

        Response reused = post(po, receipt(today(), line(po, 1, "1")), "retry-key-0001");
        assertThat(reused.status()).isEqualTo(409);
        assertThat(code(reused)).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        Response missing = send("POST", POS + "/" + po + "/receipts", body, Map.of());
        assertThat(missing.status()).isEqualTo(400);
        assertThat(code(missing)).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(received(po)).isEqualTo("8.000");
    }

    @Test
    void aFailedPostReleasesTheKeySoACorrectedRetryCanSucceed() {
        String po = poId("PO-000002");

        assertThat(code(post(po, receipt(today(), line(po, 1, "5")), "fix-and-retry-1"))).isEqualTo("OVER_RECEIPT");
        // Different body, same key: allowed because the failed attempt stored nothing.
        assertThat(post(po, receipt(today(), line(po, 1, "4")), "fix-and-retry-1").status()).isEqualTo(201);
    }

    // --- reading ---

    @Test
    void listAndDetail() {
        JsonNode all = get("/api/v1/goods-receipts").jsonBody();
        assertThat(all.get("items").findValuesAsString("receiptNumber"))
                .containsExactly("GR-000004", "GR-000003", "GR-000002", "GR-000001", "GR-000005");

        String po1 = poId("PO-000001");
        JsonNode forPo1 = get("/api/v1/goods-receipts?purchaseOrderId=" + po1).jsonBody();
        assertThat(forPo1.get("items").findValuesAsString("receiptNumber")).containsExactly("GR-000001");
        assertThat(forPo1.get("items").get(0).get("lineCount").asInt()).isEqualTo(2);
        assertThat(forPo1.get("items").get(0).get("purchaseOrder").get("poNumber").asString()).isEqualTo("PO-000001");

        LocalDate from = today().minusDays(17);
        JsonNode recent = get("/api/v1/goods-receipts?from=" + from + "&to=" + today()).jsonBody();
        assertThat(recent.get("items").findValuesAsString("receiptNumber")).containsExactly("GR-000004", "GR-000003");
        assertThat(code(get("/api/v1/goods-receipts?from=" + today() + "&to=" + from))).isEqualTo("INVALID_FILTER");

        String id = forPo1.get("items").get(0).get("id").asString();
        JsonNode detail = get("/api/v1/goods-receipts/" + id).jsonBody();
        assertThat(detail.get("lines").findValuesAsString("quantityReceived")).containsExactly("20.000", "10.000");
        assertThat(detail.get("lines").get(0).get("lineNumber").asInt()).isEqualTo(1);
        assertThat(detail.get("lines").get(0).get("unitOfMeasure").asString()).isEqualTo("BOX");
        assertThat(get("/api/v1/goods-receipts/" + UUID.randomUUID()).status()).isEqualTo(404);
    }

    @Test
    void approverCanReadButNotPostReceipts() {
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));
        String po = poId("PO-000002");

        assertThat(api.send("GET", "/api/v1/goods-receipts", approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("POST", POS + "/" + po + "/receipts", approver.token(), approver.csrfToken(),
                receipt(today(), line(po, 1, "1")), Map.of("Idempotency-Key", "approver-key-1")).status())
                .isEqualTo(403);
        // (The switch rotated the clerk's token, so check the database directly.)
        assertThat(jdbc.queryForObject("SELECT sum(quantity_received) FROM goods_receipt_items"
                + " WHERE purchase_order_id = ?::uuid", java.math.BigDecimal.class, po)).isEqualByComparingTo("6");
    }

    // --- database guarantees ---

    @Test
    void postedReceiptsAreImmutableInTheDatabase() {
        assertThatThrownBy(() -> jdbc.update("UPDATE goods_receipt_items SET quantity_received = 99"
                + " WHERE workspace_id = ?", workspace))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("UPDATE goods_receipts SET notes = 'changed' WHERE workspace_id = ?",
                workspace))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    void theDatabaseProvesAReceiptLineBelongsToTheReceiptsOrder() {
        UUID receipt = jdbc.queryForObject("SELECT id FROM goods_receipts WHERE workspace_id = ?"
                + " AND receipt_number = 'GR-000002'", UUID.class, workspace); // PO-000002's receipt
        String po3 = poId("PO-000003");
        String po3Line = lineId(po3, 1);

        // Claiming the receipt belongs to PO-000003: the receipt FK (ws, receipt, po) fails.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO goods_receipt_items (id, workspace_id, goods_receipt_id, purchase_order_id,
                                                 purchase_order_item_id, quantity_received)
                VALUES (gen_random_uuid(), ?, ?, ?::uuid, ?::uuid, 1)""", workspace, receipt, po3, po3Line))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_goods_receipt_items_receipt");
        // Keeping the receipt's real order but pointing at PO-000003's line: the line FK (ws, po, line) fails.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO goods_receipt_items (id, workspace_id, goods_receipt_id, purchase_order_id,
                                                 purchase_order_item_id, quantity_received)
                VALUES (gen_random_uuid(), ?, ?, ?::uuid, ?::uuid, 1)""", workspace, receipt, poId("PO-000002"),
                po3Line))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_goods_receipt_items_order_item");
    }

    // --- concurrency ---

    @Test
    void concurrentReceiptsCannotTogetherExceedTheOrderedQuantity() throws Exception {
        String po = poId("PO-000002"); // 4 remaining
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Response>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String key = "race-key-000" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return post(po, receipt(today(), line(po, 1, "3")), key);
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Response> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS).status());
            }

            // Each waits for the PO row lock and re-sums: exactly one 3-unit receipt fits into the remaining 4.
            assertThat(statuses).containsOnly(201, 422);
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
            assertThat(received(po)).isEqualTo("9.000");
        }
        finally {
            pool.shutdownNow();
        }
    }

    // --- helpers ---

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static String receipt(LocalDate receivedDate, String lines) {
        return "{\"receivedDate\":\"" + receivedDate + "\",\"notes\":\"Delivered to dock 2\",\"lines\":[" + lines
                + "]}";
    }

    private String line(String poId, int lineNumber, String quantity) {
        return "{\"purchaseOrderItemId\":\"" + lineId(poId, lineNumber) + "\",\"quantity\":\"" + quantity + "\"}";
    }

    /** A fresh issued order with two lines (5 EA and 1 EA), so tests do not depend on each other's receipts. */
    private String issuedOrderOfTwoLines() {
        String supplier = jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ?"
                + " AND supplier_code = 'HARBOR-01'", String.class, workspace);
        String id = send("POST", POS, """
                {"supplierId":"%s","currency":"GBP","orderDate":"%s",
                 "lines":[{"description":"Monitor arm","quantity":"5","unitOfMeasure":"EA","unitPrice":"40"},
                          {"description":"Cable tray","quantity":"1","unitOfMeasure":"EA","unitPrice":"15"}]}"""
                .formatted(supplier, today().minusDays(2)), Map.of()).jsonBody().get("id").asString();
        send("POST", POS + "/" + id + "/issue", null, Map.of());
        return id;
    }

    private Response post(String poId, String body, String key) {
        return send("POST", POS + "/" + poId + "/receipts", body, Map.of("Idempotency-Key", key));
    }

    private Response send(String method, String path, String body, Map<String, String> headers) {
        return api.send(method, path, clerk.token(), clerk.csrfToken(), body, headers);
    }

    private Response get(String path) {
        return api.send("GET", path, clerk.token(), null, null);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }

    private String poId(String number) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspace, number);
    }

    private String lineId(String poId, int lineNumber) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_order_items WHERE purchase_order_id = ?::uuid"
                + " AND line_number = ?", String.class, poId, lineNumber);
    }

    private String status(String number) {
        return statusById(poId(number));
    }

    private String statusById(String poId) {
        return jdbc.queryForObject("SELECT status FROM purchase_orders WHERE id = ?::uuid", String.class, poId);
    }

    private int receiptCount() {
        return jdbc.queryForObject("SELECT count(*) FROM goods_receipts WHERE workspace_id = ?", Integer.class,
                workspace);
    }

    /** Cumulative received quantity on line 1 of the order, as the API reports it. */
    private String received(String poId) {
        return get(POS + "/" + poId + "/receipts").jsonBody().get("lines").get(0).get("quantityReceived").asString();
    }
}
