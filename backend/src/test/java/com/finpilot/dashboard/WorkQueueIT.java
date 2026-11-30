package com.finpilot.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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

/** The personal work queue on the seeded workspace (v8), per identity, own workspace only. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkQueueIT {

    private static final String QUEUE = "/api/v1/work-queue";
    private static final String TASKS = "/api/v1/work-queue/tasks";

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
    void theClerkSeesTheirStagesAndWhatWaitsOnApprovers() {
        JsonNode q = queue(session);

        assertThat(q.get("stages").findValuesAsString("key")).containsExactly("PURCHASE_ORDERS_TO_ISSUE",
                "INVOICES_BLOCKED", "INVOICES_TO_SUBMIT", "INVOICES_TO_REVISE");
        assertThat(stage(q, "PURCHASE_ORDERS_TO_ISSUE").get("totalsByCurrency").toString())
                .isEqualTo("[{\"currency\":\"GBP\",\"amount\":\"131.25\"}]");
        JsonNode blocked = stage(q, "INVOICES_BLOCKED");
        assertThat(blocked.get("count").asLong()).isEqualTo(2);
        assertThat(blocked.get("totalsByCurrency").toString()).isEqualTo(
                "[{\"currency\":\"EUR\",\"amount\":\"2142.00\"},{\"currency\":\"USD\",\"amount\":\"567.00\"}]");
        assertThat(blocked.get("since").isNull()).isFalse();
        assertThat(q.get("toDo").asLong()).isEqualTo(5);
        // A clerk decides no approvals: both pending requests wait on someone else.
        assertThat(q.get("withAnotherPerson").get("count").asLong()).isEqualTo(2);
        assertThat(q.get("withAnotherPerson").get("totalsByCurrency").toString())
                .isEqualTo("[{\"currency\":\"GBP\",\"amount\":\"742.80\"}]");
    }

    @Test
    void anApproverSeesExactlyTheRequestsTheyMayDecide() {
        DemoSession approver = switchTo(session, "Approver");

        JsonNode q = queue(approver);

        long decidable = 0;
        for (JsonNode request : api.send("GET", "/api/v1/approval-requests", approver.token(), null, null)
                .jsonBody().get("items")) {
            if (request.get("canDecide").asBoolean()) {
                decidable++;
            }
        }
        assertThat(decidable).isPositive();
        assertThat(q.get("stages").findValuesAsString("key")).containsExactly("APPROVALS_TO_DECIDE");
        assertThat(stage(q, "APPROVALS_TO_DECIDE").get("count").asLong()).isEqualTo(decidable);
        assertThat(q.get("withAnotherPerson").get("count").asLong()).isEqualTo(2 - decidable);
    }

    @Test
    void aManagerDoesNotDecideTheirOwnSubmission() {
        DemoSession manager = switchTo(session, "Finance Manager");
        String ownSubmissions = "SELECT count(*) FROM approval_requests WHERE workspace_id = ? AND status = 'PENDING'"
                + " AND submitted_by_actor_id = ?::uuid";
        long own = jdbc.queryForObject(ownSubmissions, Long.class, workspace,
                manager.actorIdWithTitle("Finance Manager"));

        JsonNode q = queue(manager);

        assertThat(own).isPositive();
        assertThat(q.get("withAnotherPerson").get("count").asLong()).isGreaterThanOrEqualTo(own);
        assertThat(stage(q, "APPROVALS_TO_DECIDE").get("count").asLong()
                + q.get("withAnotherPerson").get("count").asLong()).isEqualTo(2);
        // The manager is a clerk too, so the clerk's stages are there as well.
        assertThat(q.get("stages").findValuesAsString("key")).contains("INVOICES_BLOCKED");
    }

    @Test
    void dueDatesCountOnlyOpenInvoicesOfThisWorkspace() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        setDates(workspace, "AP-000001", today.minusDays(10), today.minusDays(1)); // draft, overdue
        setDates(workspace, "AP-000002", today.minusDays(10), today.plusDays(3)); // draft, due soon
        setDates(workspace, "AP-000006", today.minusDays(10), today.minusDays(2)); // payment-ready: not open
        setDates(workspace, "AP-000007", today.minusDays(10), today.plusDays(1)); // rejected: not open
        DemoSession other = api.startDemo();
        setDates(TestSessions.workspaceOf(jdbc, other.token()), "AP-000003", today.minusDays(10), today.minusDays(5));

        JsonNode q = queue(session);

        long overdueBefore = jdbc.queryForObject("SELECT count(*) FROM invoices WHERE workspace_id = ?"
                + " AND status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED') AND due_date < ?", Long.class, workspace,
                today);
        assertThat(q.get("overdue").get("count").asLong()).isEqualTo(overdueBefore).isPositive();
        assertThat(q.get("overdue").get("totalsByCurrency").toString()).contains("\"USD\"").contains("820.80");
        assertThat(q.get("dueSoon").get("totalsByCurrency").toString()).contains("\"EUR\"").contains("2142.00");
        assertThat(q.get("today").asString()).isEqualTo(today.toString());
    }

    @Test
    void everyIdentityMayReadItButOnlyWithASession() {
        assertThat(api.send("GET", QUEUE, switchTo(session, "Approver").token(), null, null).status())
                .isEqualTo(200);
        assertThat(api.send("GET", QUEUE, null, null, null).status()).isIn(401, 403);
        assertThat(api.send("GET", TASKS, null, null, null).status()).isIn(401, 403);
    }

    @Test
    void theTaskListHasOneRowPerRecordBehindEachStage() {
        // Switching issues a new session token, so each switch starts from the previous one.
        DemoSession who = session;
        for (String title : List.of("AP Clerk", "Approver", "Finance Manager")) {
            who = switchTo(who, title);
            JsonNode q = queue(who);
            JsonNode t = tasks(who);

            Map<String, Long> perKind = new TreeMap<>();
            t.get("tasks").forEach(task -> perKind.merge(task.get("kind").asString(), 1L, Long::sum));
            Map<String, Long> perStage = new TreeMap<>();
            q.get("stages").forEach(s -> perStage.put(s.get("key").asString(), s.get("count").asLong()));
            assertThat(perKind).as(title).isNotEmpty().isEqualTo(perStage);
            assertThat(t.get("truncated").asBoolean()).isFalse();
        }
    }

    @Test
    void aTaskNamesItsRecordSupplierAndAmount() {
        JsonNode t = tasks(session);

        JsonNode order = first(t, "PURCHASE_ORDERS_TO_ISSUE");
        assertThat(order.get("reference").asString()).startsWith("PO-");
        assertThat(order.get("supplier").isNull()).isFalse();
        assertThat(order.get("amount").toString()).isEqualTo("{\"currency\":\"GBP\",\"amount\":\"131.25\"}");
        JsonNode blocked = first(t, "INVOICES_BLOCKED");
        assertThat(blocked.get("reference").asString()).startsWith("AP-");
        assertThat(blocked.get("supplier").asString()).isNotBlank();
        assertThat(blocked.get("since").isNull()).isFalse();
        // Oldest first.
        List<String> since = new ArrayList<>();
        t.get("tasks").forEach(task -> since.add(task.get("since").asString()));
        assertThat(since).isSorted();
    }

    @Test
    void anApproversTasksAreExactlyTheRequestsTheyMayDecide() {
        DemoSession approver = switchTo(session, "Approver");
        List<String> decidable = new ArrayList<>();
        for (JsonNode request : api.send("GET", "/api/v1/approval-requests", approver.token(), null, null)
                .jsonBody().get("items")) {
            if (request.get("canDecide").asBoolean()) {
                decidable.add(request.get("id").asString());
            }
        }

        List<String> ids = new ArrayList<>();
        tasks(approver).get("tasks").forEach(task -> ids.add(task.get("recordId").asString()));

        assertThat(ids).isNotEmpty().containsExactlyInAnyOrderElementsOf(decidable);
    }

    @Test
    void theTaskListShowsOnlyRecordsOfTheCallersWorkspace() {
        DemoSession other = api.startDemo();
        UUID otherWorkspace = TestSessions.workspaceOf(jdbc, other.token());
        // Something in the other workspace that would be a task in this one too.
        jdbc.update("UPDATE invoices SET match_status = 'OUTDATED' WHERE workspace_id = ? AND reference = 'AP-000001'",
                otherWorkspace);

        for (JsonNode task : tasks(session).get("tasks")) {
            String table = switch (task.get("kind").asString()) {
                case "PURCHASE_ORDERS_TO_ISSUE" -> "purchase_orders";
                case "READINGS_TO_CHECK" -> "ai_extraction_runs";
                case "APPROVALS_TO_DECIDE" -> "approval_requests";
                default -> "invoices";
            };
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE workspace_id = ? AND id = ?",
                    Long.class, workspace, UUID.fromString(task.get("recordId").asString())))
                    .as(task.toString()).isEqualTo(1);
        }
        assertThat(first(tasks(other), "INVOICES_TO_MATCH").get("reference").asString()).isEqualTo("AP-000001");
        assertThat(tasks(session).get("tasks").findValuesAsString("kind")).doesNotContain("INVOICES_TO_MATCH");
    }

    private void setDates(UUID ws, String reference, LocalDate invoiceDate, LocalDate dueDate) {
        jdbc.update("UPDATE invoices SET invoice_date = ?, due_date = ? WHERE workspace_id = ? AND reference = ?",
                invoiceDate, dueDate, ws, reference);
    }

    private JsonNode queue(DemoSession who) {
        Response response = api.send("GET", QUEUE, who.token(), null, null);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private JsonNode tasks(DemoSession who) {
        Response response = api.send("GET", TASKS, who.token(), null, null);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private static JsonNode first(JsonNode tasks, String kind) {
        for (JsonNode task : tasks.get("tasks")) {
            if (task.get("kind").asString().equals(kind)) {
                return task;
            }
        }
        throw new AssertionError("no task " + kind + " in " + tasks);
    }

    private static JsonNode stage(JsonNode queue, String key) {
        for (JsonNode stage : queue.get("stages")) {
            if (stage.get("key").asString().equals(key)) {
                return stage;
            }
        }
        throw new AssertionError("no stage " + key + " in " + queue);
    }

    private DemoSession switchTo(DemoSession from, String title) {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", from.token(), from.csrfToken(),
                "{\"actorId\":\"" + from.actorIdWithTitle(title) + "\"}");
        assertThat(switched.status()).as(switched.body()).isEqualTo(200);
        return DemoSession.from(switched);
    }
}
