package com.finpilot.purchaseorder;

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
 * Purchase orders (Phase 5, BR-04) over real HTTP and PostgreSQL. Cross-workspace attacks are in the isolation
 * catalogue.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class PurchaseOrderIT {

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

    // --- seed & reads ---

    @Test
    void seededOrdersAreListedNewestFirstWithDerivedTotalsAsStrings() {
        JsonNode page = get(POS).jsonBody();

        assertThat(page.get("items").findValuesAsString("poNumber"))
                .containsExactly("PO-000005", "PO-000004", "PO-000003", "PO-000002", "PO-000001", "PO-000006");
        JsonNode po1 = page.get("items").get(4);
        assertThat(po1.get("status").asString()).isEqualTo("RECEIVED"); // seed v4 receipts
        assertThat(po1.get("totalAmount").isString()).isTrue();
        assertThat(po1.get("totalAmount").asString()).isEqualTo("619.00");
        assertThat(po1.get("lineCount").asInt()).isEqualTo(2);
        assertThat(po1.get("supplier").get("supplierCode").asString()).isEqualTo("HARBOR-01");
        assertThat(page.get("items").get(0).get("status").asString()).isEqualTo("DRAFT");
    }

    @Test
    void listFiltersByStatusSupplierAndNumber() {
        assertThat(numbers("?status=DRAFT")).containsExactly("PO-000005");
        assertThat(numbers("?supplierId=" + supplierId("BLUEPEAK-03")))
                .containsExactly("PO-000004", "PO-000003", "PO-000006");
        assertThat(numbers("?q=000002")).containsExactly("PO-000002");
        assertThat(numbers("?sort=poNumber,asc&size=2")).containsExactly("PO-000001", "PO-000002");
        assertThat(code(get(POS + "?status=OPEN"))).isEqualTo("INVALID_FILTER");
    }

    @Test
    void detailShowsLinesWithFixedScaleNumbers() {
        JsonNode po = get(POS + "/" + poId("PO-000001")).jsonBody();

        JsonNode line1 = po.get("lines").get(0);
        assertThat(line1.get("lineNumber").asInt()).isEqualTo(1);
        assertThat(line1.get("quantity").asString()).isEqualTo("20.000");
        assertThat(line1.get("unitPrice").asString()).isEqualTo("24.5000");
        assertThat(line1.get("lineAmount").asString()).isEqualTo("490.00");
        assertThat(po.get("totalAmount").asString()).isEqualTo("619.00");
        assertThat(po.get("currency").asString()).isEqualTo("GBP");
    }

    // --- create ---

    @Test
    void createDraftNumbersItComputesAmountsAndAuditsIt() {
        Response created = create(body(supplierId("COPPER-02"), "EUR", """
                [{"itemCode":"BOX-S","description":"Shipping boxes","quantity":"3","unitOfMeasure":"ea",
                  "unitPrice":"0.3333"},
                 {"description":"Packing tape","quantity":"2.5","unitOfMeasure":"ROLL","unitPrice":"4.10"}]""", null));

        assertThat(created.status()).isEqualTo(201);
        JsonNode po = created.jsonBody();
        assertThat(po.get("poNumber").asString()).as("after the six seeded orders").isEqualTo("PO-000007");
        assertThat(po.get("status").asString()).isEqualTo("DRAFT");
        assertThat(po.get("lines").findValuesAsString("lineAmount")).containsExactly("1.00", "10.25");
        assertThat(po.get("lines").get(0).get("unitOfMeasure").asString()).isEqualTo("EA");
        assertThat(po.get("totalAmount").asString()).isEqualTo("11.25");
        assertThat(audit(po.get("id").asString())).containsExactly("PO_CREATED");
    }

    @Test
    void createRejectsInvalidInputWithFieldErrors() {
        Response invalid = create("""
                {"supplierId":"%s","currency":"JPY","orderDate":"2026-03-10","expectedDeliveryDate":"2026-03-01",
                 "lines":[{"description":"","quantity":"0","unitOfMeasure":"EA","unitPrice":"1.12345"}]}"""
                .formatted(supplierId("HARBOR-01")));

        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.jsonBody().get("errors").findValuesAsString("field")).contains("currency",
                "deliveryAfterOrder", "lines[0].description", "lines[0].quantity", "lines[0].unitPrice");
        assertThat(create(body(supplierId("HARBOR-01"), "EUR", "[]", null)).status()).isEqualTo(400);
    }

    @Test
    void clientsCannotSendLineAmountsOrLineNumbers() {
        Response attempt = create(body(supplierId("HARBOR-01"), "EUR", """
                [{"lineNumber":7,"description":"x","quantity":"1","unitOfMeasure":"EA","unitPrice":"1",
                  "lineAmount":"999.00"}]""", null));

        assertThat(attempt.status()).isEqualTo(400);
        assertThat(code(attempt)).isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void createRequiresAnActiveSupplierOfThisWorkspace() {
        Response inactive = create(body(supplierId("ORBIT-04"), "USD", oneLine(), null));
        assertThat(inactive.status()).isEqualTo(422);
        assertThat(code(inactive)).isEqualTo("SUPPLIER_INACTIVE");

        Response unknown = create(body(UUID.randomUUID().toString(), "USD", oneLine(), null));
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(code(unknown)).isEqualTo("REFERENCE_NOT_FOUND");
    }

    // --- update ---

    @Test
    void draftLinesCanBeReplacedWithVersionProtection() {
        String id = poId("PO-000005");
        JsonNode before = get(POS + "/" + id).jsonBody();
        String firstLineId = before.get("lines").get(0).get("id").asString();

        Response updated = put(id, body(supplierId("HARBOR-01"), "GBP", """
                [{"description":"Desk organiser, recycled plastic","quantity":"20","unitOfMeasure":"EA",
                  "unitPrice":"8.75"},
                 {"description":"Monitor stand","quantity":"2","unitOfMeasure":"EA","unitPrice":"39.99"}]""", 0L));

        assertThat(updated.status()).isEqualTo(200);
        JsonNode po = updated.jsonBody();
        assertThat(po.get("version").asLong()).isEqualTo(1);
        assertThat(po.get("lines")).hasSize(2);
        assertThat(po.get("lines").get(0).get("id").asString()).as("line ids stay stable").isEqualTo(firstLineId);
        assertThat(po.get("totalAmount").asString()).isEqualTo("254.98");

        Response stale = put(id, body(supplierId("HARBOR-01"), "GBP", oneLine(), 0L));
        assertThat(code(stale)).isEqualTo("VERSION_CONFLICT");
        assertThat(audit(id)).containsExactly("PO_UPDATED");
    }

    @Test
    void issuedOrdersAreFrozen() {
        String id = poId("PO-000001"); // issued, then fully received by the seed

        assertThat(code(put(id, body(supplierId("HARBOR-01"), "GBP", oneLine(), 1L)))).isEqualTo("INVALID_STATE");
        assertThat(code(send("DELETE", POS + "/" + id, null))).isEqualTo("INVALID_STATE");
        assertThat(code(send("POST", POS + "/" + id + "/issue", null))).isEqualTo("INVALID_STATE");
    }

    // --- lifecycle ---

    @Test
    void issueThenCancelWithAReason() {
        String id = poId("PO-000005");

        JsonNode issued = send("POST", POS + "/" + id + "/issue", null).jsonBody();
        assertThat(issued.get("status").asString()).isEqualTo("ISSUED");
        assertThat(issued.get("issuedAt").isNull()).isFalse();

        assertThat(send("POST", POS + "/" + id + "/cancel", "{\"reason\":\"too short\"}").status()).isEqualTo(400);
        JsonNode cancelled = send("POST", POS + "/" + id + "/cancel",
                "{\"reason\":\"Ordered by mistake, duplicate of PO-000001\"}").jsonBody();
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelReason").asString()).startsWith("Ordered by mistake");
        assertThat(code(send("POST", POS + "/" + id + "/cancel", "{\"reason\":\"Cancelling twice, which fails\"}")))
                .isEqualTo("INVALID_STATE");

        assertThat(audit(id)).containsExactly("PO_ISSUED", "PO_CANCELLED");
    }

    @Test
    void aPartlyReceivedOrderCanBeClosedWithAReasonButNotCancelled() {
        String partial = poId("PO-000002"); // 6 of 10 received (seed v4)

        assertThat(code(send("POST", POS + "/" + partial + "/cancel",
                "{\"reason\":\"Goods were already received\"}"))).isEqualTo("INVALID_STATE");
        assertThat(send("POST", POS + "/" + partial + "/close", "{\"reason\":\"short\"}").status()).isEqualTo(400);

        JsonNode closed = send("POST", POS + "/" + partial + "/close",
                "{\"reason\":\"Carrier cannot deliver the remaining 4 pallets\"}").jsonBody();
        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.get("closeReason").asString()).startsWith("Carrier cannot deliver");
        assertThat(closed.get("closedAt").isNull()).isFalse();
        assertThat(audit(partial)).containsExactly("PO_CLOSED");

        // Fully received and draft orders cannot be closed.
        assertThat(code(send("POST", POS + "/" + poId("PO-000001") + "/close",
                "{\"reason\":\"Nothing left to deliver here\"}"))).isEqualTo("INVALID_STATE");
        assertThat(code(send("POST", POS + "/" + poId("PO-000005") + "/close",
                "{\"reason\":\"A draft cannot be closed at all\"}"))).isEqualTo("INVALID_STATE");
    }

    @Test
    void draftsCanBeDiscardedCompletely() {
        String id = create(body(supplierId("HARBOR-01"), "GBP", oneLine(), null)).jsonBody().get("id").asString();

        assertThat(send("DELETE", POS + "/" + id, null).status()).isEqualTo(204);
        assertThat(get(POS + "/" + id).status()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM purchase_order_items WHERE purchase_order_id = ?::uuid",
                Integer.class, id)).isZero();
        assertThat(audit(id)).containsExactly("PO_CREATED", "PO_DRAFT_DISCARDED");
    }

    @Test
    void issuingNeedsTheSupplierToStillBeActive() {
        String id = create(body(supplierId("COPPER-02"), "EUR", oneLine(), null)).jsonBody().get("id").asString();
        send("POST", "/api/v1/suppliers/" + supplierId("COPPER-02") + "/deactivate", null);

        Response issue = send("POST", POS + "/" + id + "/issue", null);

        assertThat(issue.status()).isEqualTo(422);
        assertThat(code(issue)).isEqualTo("SUPPLIER_INACTIVE");
    }

    // --- roles & database guarantees ---

    @Test
    void approverCanReadButNotChangePurchaseOrders() {
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));

        assertThat(api.send("GET", POS, approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("POST", POS + "/" + poId("PO-000005") + "/issue", approver.token(),
                approver.csrfToken(), null).status()).isEqualTo(403);
        assertThat(api.send("POST", POS, approver.token(), approver.csrfToken(),
                body(supplierId("HARBOR-01"), "GBP", oneLine(), null)).status()).isEqualTo(403);
    }

    @Test
    void theDatabaseRejectsAWrongLineAmount() {
        String id = poId("PO-000005");

        assertThatThrownBy(() -> jdbc.update("UPDATE purchase_order_items SET line_amount = line_amount + 0.01"
                + " WHERE purchase_order_id = ?::uuid", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_purchase_order_items_line_amount");
    }

    @Test
    void theDatabaseRequiresAReasonAndTimestampForAClosedOrder() {
        String id = poId("PO-000002"); // partially received

        assertThatThrownBy(() -> jdbc.update("UPDATE purchase_orders SET status = 'CLOSED' WHERE id = ?::uuid", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_purchase_orders_close_consistent");
        assertThatThrownBy(() -> jdbc.update("UPDATE purchase_orders SET status = 'CLOSED', closed_at = now(),"
                + " close_reason = 'too short' WHERE id = ?::uuid", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_purchase_orders_close_reason");
        assertThat(jdbc.update("UPDATE purchase_orders SET status = 'CLOSED', closed_at = now(),"
                + " close_reason = 'Supplier cannot deliver the rest' WHERE id = ?::uuid", id)).isEqualTo(1);
    }

    // --- helpers ---

    private static String oneLine() {
        return "[{\"description\":\"Item\",\"quantity\":\"1\",\"unitOfMeasure\":\"EA\",\"unitPrice\":\"10\"}]";
    }

    private static String body(String supplierId, String currency, String lines, Long version) {
        return """
                {"supplierId":"%s","currency":"%s","orderDate":"2026-03-01","expectedDeliveryDate":"2026-03-08",
                 "notes":"Created by test",%s"lines":%s}"""
                .formatted(supplierId, currency, version == null ? "" : "\"version\":" + version + ",", lines);
    }

    private Response create(String json) {
        return send("POST", POS, json);
    }

    private Response put(String id, String json) {
        return send("PUT", POS + "/" + id, json);
    }

    private Response get(String path) {
        return api.send("GET", path, clerk.token(), null, null);
    }

    private Response send(String method, String path, String json) {
        return api.send(method, path, clerk.token(), clerk.csrfToken(), json);
    }

    private List<String> numbers(String query) {
        return get(POS + query).jsonBody().get("items").findValuesAsString("poNumber");
    }

    private String poId(String number) {
        return jdbc.queryForObject("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                String.class, workspace, number);
    }

    private String supplierId(String code) {
        return jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?",
                String.class, workspace, code);
    }

    private List<String> audit(String entityId) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_type = 'PURCHASE_ORDER'"
                + " AND entity_id = ?::uuid ORDER BY occurred_at, seq", String.class, entityId);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }
}
