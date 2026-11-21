package com.finpilot.matching;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Matching against real PostgreSQL on the seeded scenarios (business-workflows §4, §5.1): a clean match, quantity above
 * receipts, a price mismatch; correction and re-match; receipts making results outdated; quantity already billed on
 * submitted invoices; immutable history; serialised concurrent runs.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class MatchingIT {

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

    @Test
    void theCleanScenarioMatchesAndIsAudited() {
        String ap1 = invoiceId("AP-000001"); // PO-000004: 8 HR × 95.00, fully received

        Response response = match(ap1);

        assertThat(response.status()).isEqualTo(200);
        JsonNode run = response.jsonBody();
        assertThat(run.get("outcome").asString()).isEqualTo("MATCHED");
        assertThat(run.get("runNumber").asInt()).isEqualTo(2); // run 1 came with the seed (v6)
        assertThat(run.get("rulesVersion").asInt()).isEqualTo(1);
        assertThat(run.get("priceTolerancePercent").asString()).isEqualTo("0.00");
        assertThat(run.get("trigger").asString()).isEqualTo("MANUAL");
        assertThat(run.get("checkedBy").get("displayName").asString()).isEqualTo("Jordan Lee");
        assertThat(run.get("discrepancies")).isEmpty();
        JsonNode line = run.get("lines").get(0);
        assertThat(line.get("receivedQuantity").asString()).isEqualTo("8.000");
        assertThat(line.get("availableQuantity").asString()).isEqualTo("8.000");
        assertThat(line.get("poUnitPrice").asString()).isEqualTo("95.0000");
        assertThat(matchStatus(ap1)).isEqualTo("MATCHED");
        assertThat(history(ap1).findValuesAsString("action")).containsExactly("INVOICE_MATCHED");
    }

    @Test
    void quantityAboveReceiptsIsExplainedWithTheValuesCompared() {
        JsonNode run = match(invoiceId("AP-000002")).jsonBody(); // bills 10 of PO-000002, only 6 received

        assertThat(run.get("outcome").asString()).isEqualTo("EXCEPTION");
        JsonNode d = run.get("discrepancies").get(0);
        assertThat(run.get("discrepancies")).hasSize(1);
        assertThat(d.get("code").asString()).isEqualTo("QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(d.get("severity").asString()).isEqualTo("BLOCKING");
        assertThat(d.get("invoiceLine").asInt()).isEqualTo(1);
        assertThat(d.get("poLine").asInt()).isEqualTo(1);
        assertThat(d.get("expected").asString()).isEqualTo("6.000");
        assertThat(d.get("actual").asString()).isEqualTo("10.000");
        assertThat(d.get("message").asString()).isEqualTo("Invoiced 10.000 but only 6.000 received and not yet billed.");
        assertThat(run.get("lines").get(0).get("outcome").asString()).isEqualTo("DISCREPANCY");
        assertThat(matchStatus(invoiceId("AP-000002"))).isEqualTo("EXCEPTION");
    }

    @Test
    void aPriceMismatchUsesTheRuleVersionsZeroTolerance() {
        JsonNode d = match(invoiceId("AP-000003")).jsonBody().get("discrepancies").get(0);

        assertThat(d.get("code").asString()).isEqualTo("UNIT_PRICE_MISMATCH");
        assertThat(d.get("expected").asString()).isEqualTo("100.0000");
        assertThat(d.get("actual").asString()).isEqualTo("105.0000");
        assertThat(d.get("tolerancePercent").asString()).isEqualTo("0.00");
    }

    @Test
    void correctingTheDraftOutdatesTheResultAndReMatchingClearsIt() {
        String ap2 = invoiceId("AP-000002");
        match(ap2);

        long version = jdbc.queryForObject("SELECT version FROM invoices WHERE id = ?::uuid", Long.class, ap2);
        Response updated = api.send("PUT", "/api/v1/invoices/" + ap2, clerk.token(), clerk.csrfToken(), """
                {"supplierId":"%s","purchaseOrderId":"%s","invoiceNumber":"CF-88231","invoiceDate":"%s",
                 "currency":"EUR","subtotalAmount":"1080.00","taxAmount":"205.20","totalAmount":"1285.20",
                 "version":%d,"lines":[{"purchaseOrderItemId":"%s","description":"Pallet transport",
                 "quantity":"6","unitPrice":"180"}]}""".formatted(supplierId("COPPER-02"), poId("PO-000002"),
                today(), version, poLineId("PO-000002")));
        assertThat(updated.status()).isEqualTo(200);
        assertThat(matchStatus(ap2)).isEqualTo("OUTDATED"); // WF-35

        JsonNode rerun = match(ap2).jsonBody();
        assertThat(rerun.get("runNumber").asInt()).isEqualTo(3);
        assertThat(rerun.get("outcome").asString()).isEqualTo("MATCHED");
        JsonNode runs = api.send("GET", "/api/v1/invoices/" + ap2 + "/matching-results", clerk.token(), null, null)
                .jsonBody().get("items");
        assertThat(runs.findValuesAsString("outcome")).containsExactly("MATCHED", "EXCEPTION", "EXCEPTION");
        assertThat(runs.get(1).get("discrepancyCount").asInt()).isEqualTo(1);
        // The first run is still exactly as it was.
        JsonNode first = api.send("GET", "/api/v1/matching-results/" + runs.get(1).get("id").asString(),
                clerk.token(), null, null).jsonBody();
        assertThat(first.get("discrepancies").get(0).get("actual").asString()).isEqualTo("10.000");
        assertThat(first.get("invoiceReference").asString()).isEqualTo("AP-000002");
    }

    @Test
    void aReceiptOnTheOrderOutdatesItsDraftsAndReceivingTheRestResolvesTheCase() {
        String ap2 = invoiceId("AP-000002");
        match(ap2);

        Response receipt = api.send("POST", "/api/v1/purchase-orders/" + poId("PO-000002") + "/receipts",
                clerk.token(), clerk.csrfToken(),
                "{\"receivedDate\":\"" + today() + "\",\"lines\":[{\"purchaseOrderItemId\":\"" + poLineId("PO-000002")
                        + "\",\"quantity\":\"4\"}]}",
                Map.of("Idempotency-Key", "match-receipt-0001"));
        assertThat(receipt.status()).isEqualTo(201);
        assertThat(matchStatus(ap2)).isEqualTo("OUTDATED"); // WF-24

        assertThat(match(ap2).jsonBody().get("outcome").asString()).isEqualTo("MATCHED");
    }

    @Test
    void quantityBilledOnASubmittedInvoiceCannotBeBilledAgain() {
        jdbc.update("UPDATE invoices SET status = 'PENDING_APPROVAL' WHERE id = ?::uuid", invoiceId("AP-000001"));
        String second = api.send("POST", "/api/v1/invoices", clerk.token(), clerk.csrfToken(), """
                {"supplierId":"%s","purchaseOrderId":"%s","invoiceNumber":"BP-2026-0500","invoiceDate":"%s",
                 "currency":"USD","subtotalAmount":"95.00","taxAmount":"0.00","totalAmount":"95.00",
                 "lines":[{"purchaseOrderItemId":"%s","description":"Support","quantity":"1","unitPrice":"95"}]}"""
                .formatted(supplierId("BLUEPEAK-03"), poId("PO-000004"), today(), poLineId("PO-000004")))
                .jsonBody().get("id").asString();

        JsonNode run = match(second).jsonBody();

        assertThat(run.get("discrepancies").findValuesAsString("code")).containsExactly("QUANTITY_EXCEEDS_RECEIPTS");
        JsonNode line = run.get("lines").get(0);
        assertThat(line.get("receivedQuantity").asString()).isEqualTo("8.000");
        assertThat(line.get("previouslyBilledQuantity").asString()).isEqualTo("8.000");
        assertThat(line.get("availableQuantity").asString()).isEqualTo("0.000");
    }

    @Test
    void anInvoiceWithoutOrderReportsOnlyTheMissingOrder() {
        String id = api.send("POST", "/api/v1/invoices", clerk.token(), clerk.csrfToken(), """
                {"supplierId":"%s","invoiceNumber":"NOPO-1","invoiceDate":"%s","currency":"GBP",
                 "subtotalAmount":"5.00","taxAmount":"0.00","totalAmount":"5.00",
                 "lines":[{"description":"Misc","quantity":"1","unitPrice":"5"}]}"""
                .formatted(supplierId("HARBOR-01"), today())).jsonBody().get("id").asString();

        assertThat(match(id).jsonBody().get("discrepancies").findValuesAsString("code"))
                .containsExactly("PO_NOT_FOUND");
    }

    @Test
    void onlyDraftsAreMatchedAndOnlyClerksMayRunIt() {
        String ap1 = invoiceId("AP-000001");
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));

        assertThat(api.send("POST", "/api/v1/invoices/" + ap1 + "/match", approver.token(), approver.csrfToken(),
                null).status()).isEqualTo(403);
        assertThat(api.send("GET", "/api/v1/invoices/" + ap1 + "/matching-results", approver.token(), null, null)
                .status()).isEqualTo(200);

        jdbc.update("UPDATE invoices SET status = 'PENDING_APPROVAL' WHERE id = ?::uuid", ap1);
        DemoSession clerkAgain = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", approver.token(),
                approver.csrfToken(), "{\"actorId\":\"" + approver.actorIdWithTitle("AP Clerk") + "\"}"));
        Response frozen = api.send("POST", "/api/v1/invoices/" + ap1 + "/match", clerkAgain.token(),
                clerkAgain.csrfToken(), null);
        assertThat(frozen.status()).isEqualTo(409);
        assertThat(frozen.jsonBody().get("code").asString()).isEqualTo("INVALID_STATE");
        assertThat(api.send("GET", "/api/v1/matching-results/" + UUID.randomUUID(), clerkAgain.token(), null, null)
                .status()).isEqualTo(404);
    }

    @Test
    void runsAreImmutableAndGoWithADiscardedDraft() {
        String ap3 = invoiceId("AP-000003");
        match(ap3);

        assertThatThrownBy(() -> jdbc.update("UPDATE matching_runs SET outcome = 'MATCHED' WHERE invoice_id = ?::uuid",
                ap3)).isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("UPDATE matching_discrepancies SET message = 'fine'"
                + " WHERE workspace_id = ?", workspace)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");

        assertThat(api.send("DELETE", "/api/v1/invoices/" + ap3, clerk.token(), clerk.csrfToken(), null).status())
                .isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM matching_runs WHERE invoice_id = ?::uuid", Integer.class,
                ap3)).isZero();
    }

    @Test
    void concurrentRunsOnOneInvoiceAreSerialisedAndNumberedWithoutGaps() throws Exception {
        String ap1 = invoiceId("AP-000001");
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Response>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return match(ap1);
                }));
            }
            start.countDown();
            for (Future<Response> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS).status()).isEqualTo(200);
            }
        }
        finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForList("SELECT run_number FROM matching_runs WHERE invoice_id = ?::uuid"
                + " ORDER BY run_number", Integer.class, ap1)).containsExactly(1, 2, 3, 4, 5);
    }

    // --- helpers ---

    private Response match(String invoiceId) {
        return api.send("POST", "/api/v1/invoices/" + invoiceId + "/match", clerk.token(), clerk.csrfToken(), null);
    }

    private JsonNode history(String invoiceId) {
        return api.send("GET", "/api/v1/invoices/" + invoiceId + "/history", clerk.token(), null, null).jsonBody();
    }

    private String matchStatus(String invoiceId) {
        return jdbc.queryForObject("SELECT match_status FROM invoices WHERE id = ?::uuid", String.class, invoiceId);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private String invoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspace, reference);
    }

    private String poId(String number) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspace, number);
    }

    private String poLineId(String poNumber) {
        return jdbc.queryForObject("""
                SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p ON p.id = i.purchase_order_id
                 WHERE p.workspace_id = ? AND p.po_number = ? ORDER BY i.line_number LIMIT 1""",
                String.class, workspace, poNumber);
    }

    private String supplierId(String code) {
        return jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?",
                String.class, workspace, code);
    }
}
