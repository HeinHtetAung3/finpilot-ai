package com.finpilot.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/** The dashboard (BR-12) on the seeded workspace: live counts, totals per currency, recent activity, own data only. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class DashboardIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
    }

    @Test
    void theSeededWorkspace() {
        JsonNode s = summary();

        assertThat(s.get("invoices").toString()).isEqualTo(
                "{\"draft\":3,\"pendingApproval\":2,\"approved\":0,\"rejected\":1,\"paymentReady\":1}");
        assertThat(s.get("openExceptions").asLong()).isEqualTo(2);
        assertThat(s.get("purchaseOrders").get("draft").asLong()).isEqualTo(1);
        assertThat(s.get("purchaseOrders").get("open").asLong() + s.get("purchaseOrders").get("received").asLong())
                .isEqualTo(5);
        assertThat(s.get("totalsByCurrency").toString()).isEqualTo(
                "[{\"currency\":\"GBP\",\"pendingApprovalAmount\":\"742.80\",\"paymentReadyAmount\":\"0.00\"},"
                        + "{\"currency\":\"USD\",\"pendingApprovalAmount\":\"0.00\",\"paymentReadyAmount\":\"583.20\"}]");
    }

    @Test
    void invoiceVolumeCountsTheLastEightWeeksByInvoiceDate() {
        JsonNode volume = summary().get("invoiceVolume");

        assertThat(volume).hasSize(8);
        java.time.LocalDate thisWeek = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        assertThat(volume.get(7).get("weekStart").asString()).isEqualTo(thisWeek.toString());
        assertThat(volume.get(0).get("weekStart").asString()).isEqualTo(thisWeek.minusWeeks(7).toString());
        long total = 0;
        for (JsonNode week : volume) {
            total += week.get("invoices").asLong();
        }
        Long inWindow = jdbc.queryForObject("SELECT count(*) FROM invoices WHERE workspace_id = ?"
                + " AND invoice_date >= ?", Long.class, workspace, thisWeek.minusWeeks(7));
        assertThat(total).as("every invoice dated in the window, once").isEqualTo(inWindow).isEqualTo(7);
    }

    @Test
    void figuresFollowEveryChange() {
        String ap4 = invoiceId("AP-000004"); // GBP 588.00, submitted by Jordan Lee
        String request = jdbc.queryForObject("SELECT id::text FROM approval_requests WHERE invoice_id = ?::uuid",
                String.class, ap4);

        switchTo("Approver");
        assertThat(post("/api/v1/approval-requests/" + request + "/approve").status()).isEqualTo(200);
        JsonNode approved = summary();
        assertThat(approved.get("invoices").get("pendingApproval").asLong()).isEqualTo(1);
        assertThat(approved.get("invoices").get("approved").asLong()).isEqualTo(1);
        assertThat(approved.get("totalsByCurrency").get(0).get("pendingApprovalAmount").asString())
                .isEqualTo("154.80");

        switchTo("AP Clerk");
        assertThat(post("/api/v1/invoices/" + ap4 + "/payment-ready").status()).isEqualTo(200);
        JsonNode ready = summary();
        assertThat(ready.get("invoices").get("paymentReady").asLong()).isEqualTo(2); // AP-000006 from the seed
        assertThat(ready.get("totalsByCurrency").toString()).isEqualTo(
                "[{\"currency\":\"GBP\",\"pendingApprovalAmount\":\"154.80\",\"paymentReadyAmount\":\"588.00\"},"
                        + "{\"currency\":\"USD\",\"pendingApprovalAmount\":\"0.00\",\"paymentReadyAmount\":\"583.20\"}]");
        assertThat(ready.get("recentActivity").get(0).get("action").asString()).isEqualTo("INVOICE_PAYMENT_READY");
        assertThat(ready.get("recentActivity").get(0).get("entityLabel").asString()).isEqualTo("AP-000004");
        assertThat(ready.get("recentActivity").get(0).get("entityId").asString()).isEqualTo(ap4);
    }

    @Test
    void recentActivityIsNewestFirstLimitedAndHidesTechnicalIds() {
        JsonNode recent = summary().get("recentActivity");

        assertThat(recent.size()).isBetween(1, 8);
        String previous = null;
        for (JsonNode event : recent) {
            String at = event.get("occurredAt").asString();
            if (previous != null) {
                assertThat(java.time.Instant.parse(at)).isBeforeOrEqualTo(java.time.Instant.parse(previous));
            }
            previous = at;
            if (event.get("entityType").asString().startsWith("DEMO_")) {
                assertThat(event.get("entityId").isNull()).as(event.toString()).isTrue();
            }
        }
        assertThat(summary().toString()).doesNotContain(workspace.toString());
    }

    @Test
    void anotherWorkspaceDoesNotCount() {
        DemoSession other = api.startDemo();
        UUID otherWorkspace = TestSessions.workspaceOf(jdbc, other.token());
        String otherDraft = jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ?"
                + " AND reference = 'AP-000001'", String.class, otherWorkspace);
        assertThat(api.send("DELETE", "/api/v1/invoices/" + otherDraft, other.token(), other.csrfToken(), null)
                .status()).isEqualTo(204);

        assertThat(summary().get("invoices").get("draft").asLong()).isEqualTo(3);
        JsonNode theirs = api.send("GET", "/api/v1/dashboard/summary", other.token(), null, null).jsonBody();
        assertThat(theirs.get("invoices").get("draft").asLong()).isEqualTo(2);
        assertThat(theirs.get("recentActivity").get(0).get("action").asString()).isEqualTo("INVOICE_DRAFT_DISCARDED");
        assertThat(summary().get("recentActivity").findValuesAsString("action"))
                .doesNotContain("INVOICE_DRAFT_DISCARDED");
    }

    @Test
    void everyIdentityMayReadItButOnlyWithASession() {
        switchTo("Approver");
        assertThat(api.send("GET", "/api/v1/dashboard/summary", session.token(), null, null).status())
                .isEqualTo(200);
        assertThat(api.send("GET", "/api/v1/dashboard/summary", null, null, null).status()).isIn(401, 403);
    }

    // --- helpers ---

    private JsonNode summary() {
        Response response = api.send("GET", "/api/v1/dashboard/summary", session.token(), null, null);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private Response post(String path) {
        return api.send("POST", path, session.token(), session.csrfToken(), null);
    }

    private void switchTo(String title) {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}");
        assertThat(switched.status()).isEqualTo(200);
        session = DemoSession.from(switched);
    }

    private String invoiceId(String reference) {
        return jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?",
                String.class, workspace, reference);
    }
}
