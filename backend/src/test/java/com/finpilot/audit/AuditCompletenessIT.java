package com.finpilot.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Audit and authorization completeness (BR-10, api-design §4): the whole manual AP flow, from creating a supplier to
 * payment-ready, plus every other state-changing endpoint. Each successful call must write exactly one audit event of
 * its action. Before it, the identity that must not do it sends the very same request (a valid one, so the role check
 * is what stops it) and gets {@code 403 FORBIDDEN_ROLE} with no event written. A new state-changing endpoint fails this
 * test until it is exercised here and listed in {@link #ROLES}.
 */
// The wrong-identity attempts and identity switches more than double the requests of one session.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "finpilot.demo.mutation-limit-per-minute=1000")
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class AuditCompletenessIT {

    private static final Set<RequestMethod> READ_ONLY = Set.of(RequestMethod.GET, RequestMethod.HEAD,
            RequestMethod.OPTIONS);
    /** Who may call each state-changing endpoint; anything not listed here is open to every identity. */
    private static final Map<String, String> ROLES = Map.ofEntries(
            Map.entry("POST /api/v1/suppliers", "AP Clerk"),
            Map.entry("PUT /api/v1/suppliers/{id}", "AP Clerk"),
            Map.entry("POST /api/v1/suppliers/{id}/deactivate", "AP Clerk"),
            Map.entry("POST /api/v1/suppliers/{id}/reactivate", "AP Clerk"),
            Map.entry("POST /api/v1/purchase-orders", "AP Clerk"),
            Map.entry("PUT /api/v1/purchase-orders/{id}", "AP Clerk"),
            Map.entry("DELETE /api/v1/purchase-orders/{id}", "AP Clerk"),
            Map.entry("POST /api/v1/purchase-orders/{id}/issue", "AP Clerk"),
            Map.entry("POST /api/v1/purchase-orders/{id}/cancel", "AP Clerk"),
            Map.entry("POST /api/v1/purchase-orders/{id}/close", "AP Clerk"),
            Map.entry("POST /api/v1/purchase-orders/{id}/receipts", "AP Clerk"),
            Map.entry("POST /api/v1/invoices", "AP Clerk"),
            Map.entry("PUT /api/v1/invoices/{id}", "AP Clerk"),
            Map.entry("DELETE /api/v1/invoices/{id}", "AP Clerk"),
            Map.entry("POST /api/v1/invoices/{invoiceId}/documents", "AP Clerk"),
            Map.entry("DELETE /api/v1/invoices/{invoiceId}/documents/{documentId}", "AP Clerk"),
            Map.entry("POST /api/v1/invoices/{id}/match", "AP Clerk"),
            Map.entry("POST /api/v1/invoices/{id}/submit", "AP Clerk"),
            Map.entry("POST /api/v1/invoices/{id}/revise", "AP Clerk"),
            Map.entry("POST /api/v1/invoices/{id}/payment-ready", "AP Clerk"),
            Map.entry("POST /api/v1/exceptions/{id}/notes", "AP Clerk"),
            Map.entry("POST /api/v1/extractions", "AP Clerk"),
            Map.entry("POST /api/v1/extractions/samples/{sampleId}", "AP Clerk"),
            Map.entry("POST /api/v1/extractions/{id}/confirm", "AP Clerk"),
            Map.entry("POST /api/v1/extractions/{id}/discard", "AP Clerk"),
            Map.entry("POST /api/v1/approval-requests/{id}/approve", "Approver"),
            Map.entry("POST /api/v1/approval-requests/{id}/reject", "Approver"));
    /** Open to every identity on purpose: the session itself, and read-only AI help that is audited. */
    private static final Set<String> ANY_IDENTITY = Set.of("POST /api/v1/demo/sessions",
            "DELETE /api/v1/demo/session", "PUT /api/v1/demo/session/actor", "POST /api/v1/demo/workspace/reset",
            "POST /api/v1/matching-results/{id}/explanation", "POST /api/v1/assistant/questions");

    private static final byte[] PDF = "%PDF-1.4\n% FinPilot synthetic audit document\n%%EOF\n".getBytes();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private final Set<String> covered = new TreeSet<>();
    private DemoApiClient api;
    private DemoSession session;
    private String acting = "AP Clerk";
    private UUID workspace;
    private final Set<String> refused = new TreeSet<>();

    @Test
    void everyStateChangingEndpointWritesExactlyOneEventOfItsAction() {
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
        assertThat(count("SESSION_STARTED")).isEqualTo(1);
        covered.add("POST /api/v1/demo/sessions");

        // Supplier → purchase order → receipt
        JsonNode supplier = step("POST /api/v1/suppliers", "SUPPLIER_CREATED", "/api/v1/suppliers", """
                {"supplierCode":"AUDIT-01","name":"Audit Test Supplies","defaultCurrency":"USD",
                 "paymentTermsDays":30}""");
        String supplierPath = "/api/v1/suppliers/" + id(supplier);
        step("PUT /api/v1/suppliers/{id}", "SUPPLIER_UPDATED", supplierPath, """
                {"name":"Audit Test Supplies Ltd.","defaultCurrency":"USD","paymentTermsDays":14,"version":%d}"""
                .formatted(supplier.get("version").asLong()));
        step("POST /api/v1/suppliers/{id}/deactivate", "SUPPLIER_DEACTIVATED", supplierPath + "/deactivate", null);
        step("POST /api/v1/suppliers/{id}/reactivate", "SUPPLIER_REACTIVATED", supplierPath + "/reactivate", null);

        JsonNode order = createOrder(id(supplier));
        String orderPath = "/api/v1/purchase-orders/" + id(order);
        step("PUT /api/v1/purchase-orders/{id}", "PO_UPDATED", orderPath,
                orderBody(id(supplier), "10", order.get("version").asLong()));
        step("POST /api/v1/purchase-orders/{id}/issue", "PO_ISSUED", orderPath + "/issue", null);
        String poLine = api.send("GET", orderPath, session.token(), null, null).jsonBody().get("lines").get(0)
                .get("id").asString();
        step("POST /api/v1/purchase-orders/{id}/receipts", "GOODS_RECEIVED", () -> api.send("POST",
                orderPath + "/receipts", session.token(), session.csrfToken(), """
                        {"receivedDate":"%s","lines":[{"purchaseOrderItemId":"%s","quantity":"10"}]}"""
                        .formatted(LocalDate.now(ZoneOffset.UTC), poLine),
                Map.of("Idempotency-Key", UUID.randomUUID().toString())));

        step("DELETE /api/v1/purchase-orders/{id}", "PO_DRAFT_DISCARDED",
                "/api/v1/purchase-orders/" + id(createOrder(id(supplier))), null);
        String cancelled = "/api/v1/purchase-orders/" + id(createOrder(id(supplier)));
        step("POST /api/v1/purchase-orders/{id}/issue", "PO_ISSUED", cancelled + "/issue", null);
        step("POST /api/v1/purchase-orders/{id}/cancel", "PO_CANCELLED", cancelled + "/cancel",
                "{\"reason\":\"Ordered by mistake (synthetic).\"}");
        step("POST /api/v1/purchase-orders/{id}/close", "PO_CLOSED", "/api/v1/purchase-orders/"
                + one("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = 'PO-000002'")
                + "/close", "{\"reason\":\"Rest will not be delivered.\"}");

        // Invoice → documents → matching → exception note
        JsonNode invoice = createInvoice(id(supplier), id(order), poLine, "AUD-1", "99.00");
        String invoicePath = "/api/v1/invoices/" + id(invoice);
        step("PUT /api/v1/invoices/{id}", "INVOICE_UPDATED", invoicePath, invoiceBody(id(supplier), id(order),
                poLine, "AUD-1", "100.00", invoice.get("version").asLong()));
        JsonNode document = step("POST /api/v1/invoices/{invoiceId}/documents", "INVOICE_DOCUMENT_ATTACHED",
                () -> api.upload(invoicePath + "/documents", session.token(), session.csrfToken(), "audit.pdf",
                        "application/pdf", PDF));
        step("DELETE /api/v1/invoices/{invoiceId}/documents/{documentId}", "INVOICE_DOCUMENT_REMOVED",
                invoicePath + "/documents/" + id(document), null);
        JsonNode run = step("POST /api/v1/invoices/{id}/match", "INVOICE_MATCHED", invoicePath + "/match", null);
        JsonNode explained = step("POST /api/v1/matching-results/{id}/explanation", "DISCREPANCIES_EXPLAINED",
                "/api/v1/matching-results/" + id(run) + "/explanation", null);
        assertThat(explained.get("source").asString()).as("no AI by default").isEqualTo("RULES");
        assertThat(explained.get("fallback").isNull()).isTrue();
        step("DELETE /api/v1/invoices/{id}", "INVOICE_DRAFT_DISCARDED",
                "/api/v1/invoices/" + id(createInvoice(id(supplier), null, null, "AUD-2", "100.00")), null);
        step("POST /api/v1/exceptions/{id}/notes", "EXCEPTION_NOTE_ADDED", "/api/v1/exceptions/"
                + one("SELECT id::text FROM ap_exceptions WHERE workspace_id = ? AND status = 'OPEN' LIMIT 1")
                + "/notes", "{\"note\":\"Asked the supplier (synthetic).\"}");

        // Extraction: an unreadable upload, a discarded reading and a confirmed one
        step("POST /api/v1/extractions", "AI_EXTRACTION_REQUESTED", () -> api.upload("/api/v1/extractions",
                session.token(), session.csrfToken(), "audit.pdf", "application/pdf", PDF));
        JsonNode reading = step("POST /api/v1/extractions/samples/{sampleId}", "AI_EXTRACTION_REQUESTED",
                "/api/v1/extractions/samples/docking-stations", null);
        step("POST /api/v1/extractions/{id}/discard", "AI_EXTRACTION_DISCARDED",
                "/api/v1/extractions/" + id(reading) + "/discard", null);
        JsonNode confirmed = step("POST /api/v1/extractions/samples/{sampleId}", "AI_EXTRACTION_REQUESTED",
                "/api/v1/extractions/samples/docking-stations", null);
        step("POST /api/v1/extractions/{id}/confirm", "AI_EXTRACTION_CONFIRMED", "/api/v1/extractions/"
                + id(confirmed) + "/confirm", invoiceBody(id(supplier), null, null, "AUD-3", "100.00", null));

        // Assistant: a read-only question is still audited (its length, not its text)
        step("POST /api/v1/assistant/questions", "ASSISTANT_QUESTION_ANSWERED", "/api/v1/assistant/questions",
                "{\"question\":\"Which invoices are blocked?\"}");

        // Submit → reject → revise → submit → approve → payment-ready
        String blocked = "/api/v1/invoices/"
                + one("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = 'AP-000003'") + "/submit";
        assertThat(post(blocked, null).status()).isEqualTo(422);
        assertThat(count("INVOICE_SUBMISSION_BLOCKED")).as("a blocked submission is audited too").isEqualTo(1);

        JsonNode first = step("POST /api/v1/invoices/{id}/submit", "INVOICE_SUBMITTED", invoicePath + "/submit", null);
        switchTo("Approver");
        step("POST /api/v1/approval-requests/{id}/reject", "INVOICE_REJECTED",
                "/api/v1/approval-requests/" + id(first) + "/reject", "{\"reason\":\"Please correct the date.\"}");
        switchTo("AP Clerk");
        step("POST /api/v1/invoices/{id}/revise", "INVOICE_REVISED", invoicePath + "/revise", null);
        JsonNode second = step("POST /api/v1/invoices/{id}/submit", "INVOICE_SUBMITTED", invoicePath + "/submit",
                null);
        switchTo("Approver");
        step("POST /api/v1/approval-requests/{id}/approve", "INVOICE_APPROVED",
                "/api/v1/approval-requests/" + id(second) + "/approve", null);
        int before = total();
        assertThat(post("/api/v1/approval-requests/" + id(second) + "/approve", null).status()).isEqualTo(409);
        assertThat(total()).as("a refused action changes nothing, so it is not audited").isEqualTo(before);
        switchTo("AP Clerk");
        step("POST /api/v1/invoices/{id}/payment-ready", "INVOICE_PAYMENT_READY", invoicePath + "/payment-ready",
                null);

        // The whole story of the invoice, through the API, newest first.
        assertThat(api.send("GET", "/api/v1/audit-events?entityType=INVOICE&entityId=" + id(invoice),
                session.token(), null, null).jsonBody().get("items").findValuesAsString("action"))
                .containsExactly("INVOICE_PAYMENT_READY", "INVOICE_APPROVED", "INVOICE_SUBMITTED", "INVOICE_REVISED",
                        "INVOICE_REJECTED", "INVOICE_SUBMITTED", "DISCREPANCIES_EXPLAINED",
                        "INVOICE_MATCHED", "INVOICE_DOCUMENT_REMOVED", "INVOICE_DOCUMENT_ATTACHED", "INVOICE_UPDATED", "INVOICE_CREATED");

        // Reset moves the session to a new workspace; ending the demo is the last event.
        Response reset = post("/api/v1/demo/workspace/reset", "{\"confirmation\":\"RESET\"}");
        assertThat(reset.status()).isEqualTo(200);
        session = DemoSession.from(reset);
        workspace = TestSessions.workspaceOf(jdbc, session.token());
        assertThat(count("WORKSPACE_RESET")).isEqualTo(1);
        covered.add("POST /api/v1/demo/workspace/reset");
        step("DELETE /api/v1/demo/session", "SESSION_ENDED", "/api/v1/demo/session", null);

        assertThat(covered).as("state-changing endpoints exercised with their audit event")
                .containsExactlyElementsOf(stateChangingEndpoints());
        Set<String> classified = new TreeSet<>(ROLES.keySet());
        classified.addAll(ANY_IDENTITY);
        assertThat(classified).as("every state-changing endpoint has a documented role (api-design §4)")
                .containsExactlyElementsOf(stateChangingEndpoints());
        assertThat(refused).as("every role-restricted endpoint refused the other identity")
                .containsExactlyElementsOf(new TreeSet<>(ROLES.keySet()));
    }

    // --- helpers ---

    private JsonNode step(String endpoint, String action, String path, String body) {
        String method = endpoint.substring(0, endpoint.indexOf(' '));
        return step(endpoint, action, () -> api.send(method, path, session.token(), session.csrfToken(), body));
    }

    private JsonNode step(String endpoint, String action, Supplier<Response> call) {
        String allowed = ROLES.get(endpoint);
        if (allowed != null) {
            // The other identity sends the same valid request first: refused by role, nothing written.
            String as = acting;
            switchTo(allowed.equals("AP Clerk") ? "Approver" : "AP Clerk");
            int events = count(action);
            Response wrong = call.get();
            assertThat(wrong.status()).as(endpoint + " as " + acting + ": " + wrong.body()).isEqualTo(403);
            assertThat(wrong.jsonBody().get("code").asString()).as(endpoint).isEqualTo("FORBIDDEN_ROLE");
            assertThat(count(action)).as(endpoint + " refused, but " + action + " written").isEqualTo(events);
            refused.add(endpoint);
            switchTo(as);
        }
        int before = count(action);
        Response response = call.get();
        assertThat(response.status()).as(endpoint + " " + response.body()).isBetween(200, 299);
        assertThat(count(action)).as(action + " written by " + endpoint).isEqualTo(before + 1);
        covered.add(endpoint);
        return response.status() == 204 ? null : response.jsonBody();
    }

    private void switchTo(String title) {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}");
        assertThat(switched.status()).isEqualTo(200);
        session = DemoSession.from(switched);
        acting = title;
        String latest = jdbc.queryForObject("SELECT action FROM audit_logs WHERE workspace_id = ?"
                + " ORDER BY occurred_at DESC, seq DESC LIMIT 1", String.class, workspace);
        assertThat(latest).isEqualTo("ACTOR_SWITCHED");
        covered.add("PUT /api/v1/demo/session/actor");
    }

    private Set<String> stateChangingEndpoints() {
        Set<String> endpoints = new TreeSet<>();
        for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
            for (String path : info.getPatternValues()) {
                info.getMethodsCondition().getMethods().stream()
                        .filter(method -> path.startsWith("/api/v1/") && !READ_ONLY.contains(method))
                        .forEach(method -> endpoints.add(method + " " + path));
            }
        }
        return endpoints;
    }

    private Response post(String path, String body) {
        return api.send("POST", path, session.token(), session.csrfToken(), body);
    }

    private JsonNode createOrder(String supplierId) {
        return step("POST /api/v1/purchase-orders", "PO_CREATED", "/api/v1/purchase-orders",
                orderBody(supplierId, "5", null));
    }

    private static String orderBody(String supplierId, String quantity, Long version) {
        return """
                {"supplierId":"%s","currency":"USD","orderDate":"2026-01-10",%s
                 "lines":[{"description":"Audit test item","quantity":"%s","unitOfMeasure":"EA","unitPrice":"10.00"}]}"""
                .formatted(supplierId, version == null ? "" : "\"version\":" + version + ",", quantity);
    }

    private JsonNode createInvoice(String supplierId, String orderId, String poLine, String number, String amount) {
        return step("POST /api/v1/invoices", "INVOICE_CREATED", "/api/v1/invoices",
                invoiceBody(supplierId, orderId, poLine, number, amount, null));
    }

    private static String invoiceBody(String supplierId, String orderId, String poLine, String number, String amount,
            Long version) {
        return """
                {"supplierId":"%s","purchaseOrderId":%s,"invoiceNumber":"%s","invoiceDate":"2026-01-20",
                 "currency":"USD","subtotalAmount":"%s","taxAmount":"0.00","totalAmount":"%s",%s
                 "lines":[{"purchaseOrderItemId":%s,"description":"Audit test item","quantity":"10",
                 "unitPrice":"10.00"}]}""".formatted(supplierId, quoted(orderId), number, amount, amount,
                version == null ? "" : "\"version\":" + version + ",", quoted(poLine));
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String id(JsonNode node) {
        return node.get("id").asString();
    }

    private String one(String sql) {
        return jdbc.queryForObject(sql, String.class, workspace);
    }

    private int count(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ? AND action = ?",
                Integer.class, workspace, action);
    }

    private int total() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ?", Integer.class, workspace);
    }
}
