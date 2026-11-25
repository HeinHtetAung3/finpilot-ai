package com.finpilot.apexception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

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
 * AP exceptions against real PostgreSQL (business-workflows §3.5, WF-40..WF-44): opened by the seed's matching runs,
 * kept up to date and resolved only by later runs, recurrence links, investigation notes, filters and the
 * database's one-open-per-issue and append-only guarantees.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class ExceptionIT {

    private static final String EXCEPTIONS = "/api/v1/exceptions";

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
    void theSeedStartsWithTwoOpenExceptionsExplainedFromTheirRun() {
        JsonNode queue = get(EXCEPTIONS).jsonBody().get("items");

        assertThat(queue.findValuesAsString("code"))
                .containsExactlyInAnyOrder("QUANTITY_EXCEEDS_RECEIPTS", "UNIT_PRICE_MISMATCH");
        JsonNode quantity = byCode(queue, "QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(quantity.get("status").asString()).isEqualTo("OPEN");
        assertThat(quantity.get("severity").asString()).isEqualTo("BLOCKING");
        assertThat(quantity.get("invoice").get("reference").asString()).isEqualTo("AP-000002");
        assertThat(quantity.get("invoiceLine").asInt()).isEqualTo(1);
        assertThat(quantity.get("expected").asString()).isEqualTo("6.000");
        assertThat(quantity.get("actual").asString()).isEqualTo("10.000");
        assertThat(quantity.get("message").asString()).contains("only 6.000 received");

        JsonNode detail = get(EXCEPTIONS + "/" + quantity.get("id").asString()).jsonBody();
        assertThat(detail.get("openedByRun").asInt()).isEqualTo(1);
        assertThat(detail.get("lastSeenRun").asInt()).isEqualTo(1);
        assertThat(detail.get("events").findValuesAsString("type")).containsExactly("OPENED");
        assertThat(detail.get("events").get(0).get("actor").asString()).isEqualTo("Matching");
        assertThat(detail.get("events").get(0).get("runNumber").asInt()).isEqualTo(1);
    }

    @Test
    void reMatchingKeepsAStillFoundIssueOpenAndResolvesItOnceTheDataIsCorrected() {
        String ap3 = invoiceId("AP-000003"); // unit price 105.00 vs 100.00 ordered

        JsonNode again = match(ap3);
        assertThat(again.get("exceptionsOpened").asInt()).isZero();
        assertThat(again.get("exceptionsResolved").asInt()).isZero();
        String exceptionId = openExceptionId(ap3, "UNIT_PRICE_MISMATCH");
        assertThat(get(EXCEPTIONS + "/" + exceptionId).jsonBody().get("lastSeenRun").asInt()).isEqualTo(2);

        correctPrice(ap3, "100");
        JsonNode corrected = match(ap3);
        assertThat(corrected.get("outcome").asString()).isEqualTo("MATCHED");
        assertThat(corrected.get("exceptionsResolved").asInt()).isEqualTo(1);

        JsonNode resolved = get(EXCEPTIONS + "/" + exceptionId).jsonBody();
        assertThat(resolved.get("status").asString()).isEqualTo("RESOLVED");
        assertThat(resolved.get("resolvedByRun").asInt()).isEqualTo(3);
        assertThat(resolved.get("resolutionType").asString()).isEqualTo("DATA_CORRECTED");
        assertThat(resolved.get("resolvedAt").isNull()).isFalse();
        assertThat(resolved.get("events").findValuesAsString("type")).containsExactly("OPENED", "RESOLVED");

        assertThat(get(EXCEPTIONS).jsonBody().get("items").findValuesAsString("code"))
                .containsExactly("QUANTITY_EXCEEDS_RECEIPTS");
        JsonNode resolvedQueue = get(EXCEPTIONS + "?status=RESOLVED").jsonBody().get("items");
        assertThat(resolvedQueue.findValuesAsString("code")).containsExactly("UNIT_PRICE_MISMATCH");
        assertThat(resolvedQueue.get(0).get("id").asString()).isEqualTo(exceptionId);
        assertThat(history(ap3)).anySatisfy(entry -> assertThat(entry).contains("exceptions"));
    }

    @Test
    void anIssueThatComesBackIsANewExceptionLinkedToTheOldOne() {
        String ap3 = invoiceId("AP-000003");
        String first = openExceptionId(ap3, "UNIT_PRICE_MISMATCH");
        correctPrice(ap3, "100");
        match(ap3);

        correctPrice(ap3, "105");
        JsonNode back = match(ap3);

        assertThat(back.get("exceptionsOpened").asInt()).isEqualTo(1);
        String second = openExceptionId(ap3, "UNIT_PRICE_MISMATCH");
        assertThat(second).isNotEqualTo(first);
        assertThat(get(EXCEPTIONS + "/" + second).jsonBody().get("previousExceptionId").asString()).isEqualTo(first);
    }

    @Test
    void clerksDocumentTheInvestigationWithAuditedNotes() {
        String id = openExceptionId(invoiceId("AP-000002"), "QUANTITY_EXCEEDS_RECEIPTS");

        Response added = api.send("POST", EXCEPTIONS + "/" + id + "/notes", clerk.token(), clerk.csrfToken(),
                "{\"note\":\"  Carrier confirmed 4 pallets arrive Friday; waiting for the receipt.  \"}");

        assertThat(added.status()).isEqualTo(200);
        JsonNode events = added.jsonBody().get("events");
        assertThat(events.findValuesAsString("type")).containsExactly("OPENED", "NOTE_ADDED");
        assertThat(events.get(1).get("actor").asString()).isEqualTo("Jordan Lee");
        assertThat(events.get(1).get("note").asString())
                .isEqualTo("Carrier confirmed 4 pallets arrive Friday; waiting for the receipt.");
        assertThat(added.jsonBody().get("noteCount").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT summary FROM audit_logs WHERE workspace_id = ?"
                + " AND action = 'EXCEPTION_NOTE_ADDED'", String.class, workspace))
                .contains("AP-000002").doesNotContain("Carrier");

        assertThat(api.send("POST", EXCEPTIONS + "/" + id + "/notes", clerk.token(), clerk.csrfToken(),
                "{\"note\":\"ok\"}").status()).as("too short").isEqualTo(400);
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));
        assertThat(api.send("GET", EXCEPTIONS + "/" + id, approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("POST", EXCEPTIONS + "/" + id + "/notes", approver.token(), approver.csrfToken(),
                "{\"note\":\"Approvers only read the queue\"}").status()).isEqualTo(403);
    }

    @Test
    void thereIsNoWayToResolveAnExceptionByHand() {
        String id = openExceptionId(invoiceId("AP-000002"), "QUANTITY_EXCEEDS_RECEIPTS");

        Response resolve = api.send("POST", EXCEPTIONS + "/" + id + "/resolve", clerk.token(), clerk.csrfToken(),
                "{}");

        assertThat(resolve.status()).isIn(404, 405);
        assertThat(get(EXCEPTIONS + "/" + id).jsonBody().get("status").asString()).isEqualTo("OPEN");
    }

    @Test
    void filters() {
        String ap2 = invoiceId("AP-000002");

        assertThat(get(EXCEPTIONS + "?invoiceId=" + ap2).jsonBody().get("items").findValuesAsString("code"))
                .containsExactly("QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(get(EXCEPTIONS + "?code=UNIT_PRICE_MISMATCH").jsonBody().get("items")
                .findValuesAsString("code")).containsExactly("UNIT_PRICE_MISMATCH");
        assertThat(get(EXCEPTIONS + "?status=RESOLVED").jsonBody().get("items")).isEmpty();
        assertThat(get(EXCEPTIONS + "?status=WAIVED").jsonBody().get("code").asString()).isEqualTo("INVALID_FILTER");
        assertThat(get(EXCEPTIONS + "?code=SOMETHING").jsonBody().get("code").asString())
                .isEqualTo("INVALID_FILTER");
        assertThat(get(EXCEPTIONS + "/" + UUID.randomUUID()).status()).isEqualTo(404);
    }

    @Test
    void theDatabaseAllowsOneOpenExceptionPerIssueAndKeepsTheTimelineAppendOnly() {
        String ap2 = invoiceId("AP-000002");
        String id = openExceptionId(ap2, "QUANTITY_EXCEEDS_RECEIPTS");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO ap_exceptions (id, workspace_id, invoice_id, code, severity, invoice_line_number, message,
                                           status, opened_by_run_id, last_seen_run_id, opened_at)
                SELECT gen_random_uuid(), workspace_id, invoice_id, code, severity, invoice_line_number, message,
                       'OPEN', opened_by_run_id, last_seen_run_id, now()
                  FROM ap_exceptions WHERE id = ?::uuid""", id))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uk_ap_exceptions_open");
        assertThatThrownBy(() -> jdbc.update("UPDATE ap_exceptions SET status = 'RESOLVED' WHERE id = ?::uuid", id))
                .as("resolution needs its run and time").isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_ap_exceptions_resolved_consistent");
        assertThatThrownBy(() -> jdbc.update("UPDATE ap_exception_events SET event_type = 'RESOLVED'"
                + " WHERE exception_id = ?::uuid", id)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    void discardingADraftRemovesItsExceptions() {
        String ap2 = invoiceId("AP-000002");

        assertThat(api.send("DELETE", "/api/v1/invoices/" + ap2, clerk.token(), clerk.csrfToken(), null).status())
                .isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM ap_exceptions WHERE invoice_id = ?::uuid", Integer.class,
                ap2)).isZero();
    }

    // --- helpers ---

    private JsonNode match(String invoiceId) {
        Response response = api.send("POST", "/api/v1/invoices/" + invoiceId + "/match", clerk.token(),
                clerk.csrfToken(), null);
        assertThat(response.status()).isEqualTo(200);
        return response.jsonBody();
    }

    /** Changes the unit price of the invoice's only line (keeping totals consistent with it). */
    private void correctPrice(String invoiceId, String price) {
        JsonNode inv = get("/api/v1/invoices/" + invoiceId).jsonBody();
        String amount = new java.math.BigDecimal(price).multiply(new java.math.BigDecimal("5")).setScale(2)
                .toPlainString();
        Response updated = api.send("PUT", "/api/v1/invoices/" + invoiceId, clerk.token(), clerk.csrfToken(), """
                {"supplierId":"%s","purchaseOrderId":"%s","invoiceNumber":"%s","invoiceDate":"%s",
                 "currency":"USD","subtotalAmount":"%s","taxAmount":"0.00","totalAmount":"%s","version":%d,
                 "lines":[{"purchaseOrderItemId":"%s","description":"Docking station","quantity":"5","unitPrice":"%s"}]}"""
                .formatted(inv.get("supplier").get("id").asString(), inv.get("purchaseOrder").get("id").asString(),
                        inv.get("invoiceNumber").asString(), LocalDate.now(ZoneOffset.UTC), amount, amount,
                        inv.get("version").asLong(), inv.get("lines").get(0).get("purchaseOrderLine").get("id")
                                .asString(), price));
        assertThat(updated.status()).isEqualTo(200);
    }

    private String openExceptionId(String invoiceId, String code) {
        return jdbc.queryForObject("SELECT id::text FROM ap_exceptions WHERE invoice_id = ?::uuid AND code = ?"
                + " AND status = 'OPEN'", String.class, invoiceId, code);
    }

    private List<String> history(String invoiceId) {
        return jdbc.queryForList("SELECT action || ' ' || coalesce(changes::text, '') FROM audit_logs"
                + " WHERE entity_id = ?::uuid ORDER BY occurred_at, seq", String.class, invoiceId);
    }

    private static JsonNode byCode(JsonNode items, String code) {
        for (JsonNode item : items) {
            if (code.equals(item.get("code").asString())) {
                return item;
            }
        }
        throw new AssertionError("No exception " + code);
    }

    private Response get(String path) {
        return api.send("GET", path, clerk.token(), null, null);
    }

    private String invoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspace, reference);
    }
}
