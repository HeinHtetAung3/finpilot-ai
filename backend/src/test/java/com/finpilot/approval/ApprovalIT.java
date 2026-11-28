package com.finpilot.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.approval.application.ApprovalService;
import com.finpilot.common.web.ApiException;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.DemoAuthentication;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Submission and approval against real PostgreSQL (WF-31..WF-33, WF-50..WF-54, WF-61): evidence run, blocked
 * submissions, maker-checker in the service and in the database, routing, reject → revise → resubmit, payment-ready,
 * roles, and the races that the row locks must serialise.
 *
 * <p>Seed v7: AP-000004 pending (submitted by Jordan, AP Clerk), AP-000005 pending (submitted by Morgan, Finance
 * Manager), AP-000001 a matching draft, AP-000002 and AP-000003 drafts with blocking exceptions.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class ApprovalIT {

    private static final String CLERK = "AP Clerk";
    private static final String APPROVER = "Approver";
    private static final String MANAGER = "Finance Manager";
    private static final String REASON = "Unit price was not agreed with the supplier.";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApprovalService approvals;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
    }

    // --- queue ---

    @Test
    void theSeededQueueIsOldestFirstAndSaysWhoMayDecide() {
        JsonNode asClerk = get("/api/v1/approval-requests").jsonBody().get("items");
        assertThat(asClerk).hasSize(2);
        assertThat(references(asClerk)).containsExactly("AP-000004", "AP-000005");
        JsonNode first = asClerk.get(0);
        assertThat(first.get("status").asString()).isEqualTo("PENDING");
        assertThat(first.get("submittedBy").get("displayName").asString()).isEqualTo("Jordan Lee");
        assertThat(first.get("invoice").get("totalAmount").asString()).isEqualTo("588.00");
        assertThat(first.get("invoice").get("currency").asString()).isEqualTo("GBP");
        assertThat(blockedReasons(asClerk)).containsExactly("NOT_APPROVER", "NOT_APPROVER");

        as(MANAGER);
        JsonNode asManager = get("/api/v1/approval-requests").jsonBody().get("items");
        assertThat(asManager.get(0).get("canDecide").asBoolean()).isTrue();
        assertThat(asManager.get(1).get("canDecide").asBoolean()).isFalse();
        assertThat(asManager.get(1).get("blockedReason").asString()).isEqualTo("OWN_SUBMISSION");

        as(APPROVER);
        JsonNode asApprover = get("/api/v1/approval-requests").jsonBody().get("items");
        assertThat(asApprover.get(0).get("canDecide").asBoolean()).isTrue();
        assertThat(asApprover.get(1).get("canDecide").asBoolean()).isTrue();

        assertThat(code(get("/api/v1/approval-requests?status=WAITING"))).isEqualTo("INVALID_FILTER");
        // Seed v8: AP-000006 was approved (and is payment-ready), AP-000007 rejected.
        assertThat(references(get("/api/v1/approval-requests?status=APPROVED").jsonBody().get("items")))
                .containsExactly("AP-000006");
        assertThat(references(get("/api/v1/approval-requests?status=REJECTED").jsonBody().get("items")))
                .containsExactly("AP-000007");
        assertThat(references(get("/api/v1/approval-requests?invoiceId=" + invoiceId("AP-000005")).jsonBody()
                .get("items"))).containsExactly("AP-000005");
    }

    // --- submission ---

    @Test
    void submittingRerunsMatchingCreatesThePendingRequestAndAuditsIt() {
        String ap1 = invoiceId("AP-000001");

        Response response = submit(ap1, null);

        assertThat(response.status()).isEqualTo(201);
        JsonNode request = response.jsonBody();
        assertThat(request.get("status").asString()).isEqualTo("PENDING");
        assertThat(request.get("invoiceRevision").asInt()).isEqualTo(1);
        assertThat(request.get("submittedBy").get("displayName").asString()).isEqualTo("Jordan Lee");
        assertThat(request.get("decision").isNull()).isTrue();
        assertThat(request.get("evidence").get("trigger").asString()).isEqualTo("SUBMIT");
        assertThat(request.get("evidence").get("outcome").asString()).isEqualTo("MATCHED");
        assertThat(request.get("evidence").get("runNumber").asInt()).isEqualTo(2);
        assertThat(invoiceStatus(ap1)).isEqualTo("PENDING_APPROVAL");
        assertThat(auditActions(ap1)).containsExactly("INVOICE_SUBMITTED");

        assertThat(code(submit(ap1, null))).as("second submission").isEqualTo("INVALID_STATE");
        assertThat(code(post("/api/v1/invoices/" + ap1 + "/match", null))).as("frozen evidence (WF-62)")
                .isEqualTo("INVALID_STATE");
        assertThat(api.send("DELETE", "/api/v1/invoices/" + ap1, session.token(), session.csrfToken(), null).status())
                .isEqualTo(409);
        assertThat(runCount(ap1)).isEqualTo(2);
    }

    @Test
    void aSubmissionIsCheckedAgainInsideTheTransactionWhenTheLastResultIsOutdated() {
        String ap1 = invoiceId("AP-000001");
        // A stale MATCHED: the stored result no longer describes the data (WF-61).
        jdbc.update("UPDATE invoice_items SET quantity = 9, line_amount = 855.00 WHERE invoice_id = ?::uuid", ap1);
        assertThat(matchStatus(ap1)).isEqualTo("MATCHED");

        Response response = submit(ap1, null);

        assertThat(response.status()).isEqualTo(422);
        assertThat(invoiceStatus(ap1)).isEqualTo("DRAFT");
        assertThat(matchStatus(ap1)).isEqualTo("EXCEPTION");
    }

    @Test
    void aBlockedSubmissionReturnsItsMatchingResultAndKeepsTheRun() {
        String ap2 = invoiceId("AP-000002");
        int before = runCount(ap2);

        Response response = submit(ap2, null);

        assertThat(response.status()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("MATCHING_FAILED");
        JsonNode result = response.jsonBody().get("matchingResult");
        assertThat(result.get("trigger").asString()).isEqualTo("SUBMIT");
        assertThat(result.get("discrepancies").get(0).get("code").asString()).isEqualTo("QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(runCount(ap2)).as("the run that blocked it is committed").isEqualTo(before + 1);
        assertThat(invoiceStatus(ap2)).isEqualTo("DRAFT");
        assertThat(requestCount(ap2)).isZero();
        assertThat(auditActions(ap2)).containsExactly("INVOICE_SUBMISSION_BLOCKED");
        assertThat(one("SELECT coalesce(changes::text, '') FROM audit_logs WHERE entity_id = ?::uuid", ap2))
                .as("EXCEPTION before and after is not a change").doesNotContain("matchStatus");
    }

    @Test
    void pendingInvoicesReserveReceivedQuantity() {
        // PO-000004: 8 received, AP-000001 bills 8. Once it is pending, nothing is left for a second invoice.
        assertThat(submit(invoiceId("AP-000001"), null).status()).isEqualTo(201);

        Response second = submit(createOnPo4("BP-2026-0900"), null);

        assertThat(second.status()).isEqualTo(422);
        assertThat(second.jsonBody().get("matchingResult").get("discrepancies").get(0).get("code").asString())
                .isEqualTo("QUANTITY_EXCEEDS_RECEIPTS");
    }

    // --- maker-checker ---

    @Test
    void nobodyDecidesTheirOwnSubmissionNotEvenTheManagerWithBothRoles() {
        String own = requestId("AP-000005"); // submitted by Morgan
        as(MANAGER);

        assertThat(code(approve(own))).isEqualTo("SELF_APPROVAL_NOT_ALLOWED");
        assertThat(code(reject(own, REASON))).isEqualTo("SELF_APPROVAL_NOT_ALLOWED");
        assertThat(requestStatus(own)).isEqualTo("PENDING");
        assertThat(decisionCount(own)).isZero();
        assertThat(invoiceStatus(invoiceId("AP-000005"))).isEqualTo("PENDING_APPROVAL");

        // The same request, another identity: allowed.
        as(APPROVER);
        Response approved = approve(own);
        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.jsonBody().get("decision").get("decidedBy").get("displayName").asString())
                .isEqualTo("Sam Rivera");
        assertThat(invoiceStatus(invoiceId("AP-000005"))).isEqualTo("APPROVED");
    }

    @Test
    void theDatabaseItselfRejectsSelfApprovalForgedSubmittersAndChangedDecisions() {
        String request = requestId("AP-000004");
        UUID jordan = actor(CLERK);
        UUID sam = actor(APPROVER);

        assertThatThrownBy(() -> insertDecision(request, jordan, jordan, "APPROVED", null))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ck_approval_decisions_maker_checker");
        // Lying about the submitter to get around the CHECK fails on the composite FK.
        assertThatThrownBy(() -> insertDecision(request, sam, jordan, "APPROVED", null))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_approval_decisions_request");
        assertThatThrownBy(() -> insertDecision(request, jordan, sam, "REJECTED", "too short"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ck_approval_decisions_reason");

        insertDecision(request, jordan, sam, "APPROVED", null);
        assertThatThrownBy(() -> insertDecision(request, jordan, sam, "REJECTED", REASON))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_approval_decisions_request");
        assertThatThrownBy(() -> jdbc.update("UPDATE approval_decisions SET decision = 'REJECTED', reason = ?"
                + " WHERE approval_request_id = ?::uuid", REASON, request))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
    }

    @Test
    void theDatabaseAllowsOnePendingRequestPerInvoiceAndOneRequestPerRevision() {
        String copy = """
                INSERT INTO approval_requests (id, workspace_id, invoice_id, invoice_revision, matching_run_id,
                                               submitted_by_actor_id, submitted_at, status, decided_at)
                SELECT gen_random_uuid(), workspace_id, invoice_id, invoice_revision + ?, matching_run_id,
                       submitted_by_actor_id, submitted_at, ?, CASE WHEN ? = 'PENDING' THEN NULL ELSE now() END
                  FROM approval_requests WHERE id = ?::uuid""";
        String request = requestId("AP-000004");

        assertThatThrownBy(() -> jdbc.update(copy, 1, "PENDING", "PENDING", request))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_approval_requests_pending");
        assertThatThrownBy(() -> jdbc.update(copy, 0, "REJECTED", "REJECTED", request))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_approval_requests_revision");
    }

    // --- decisions ---

    @Test
    void approvalRecordsTheDecisionOnceAndKeepsTheCommentOutOfTheAudit() {
        String request = requestId("AP-000004");
        String ap4 = invoiceId("AP-000004");
        as(APPROVER);

        Response approved = post("/api/v1/approval-requests/" + request + "/approve",
                "{\"comment\":\"  Checked against the delivery note.  \"}");

        assertThat(approved.status()).isEqualTo(200);
        JsonNode body = approved.jsonBody();
        assertThat(body.get("status").asString()).isEqualTo("APPROVED");
        assertThat(body.get("decidedAt").isNull()).isFalse();
        assertThat(body.get("decision").get("reason").asString()).isEqualTo("Checked against the delivery note.");
        assertThat(body.get("blockedReason").asString()).isEqualTo("DECIDED");
        assertThat(body.get("invoice").get("status").asString()).isEqualTo("APPROVED");
        assertThat(auditActions(ap4)).containsExactly("INVOICE_APPROVED");
        assertThat(auditText(ap4)).contains("with a comment (34 characters)").doesNotContain("delivery note");

        assertThat(code(approve(request))).isEqualTo("INVALID_STATE");
        assertThat(code(reject(request, REASON))).isEqualTo("INVALID_STATE");
        assertThat(decisionCount(request)).isEqualTo(1);
    }

    @Test
    void aRejectionNeedsARealReason() {
        String request = requestId("AP-000004");
        as(APPROVER);

        assertThat(code(reject(request, "too short"))).isEqualTo("VALIDATION_FAILED");
        assertThat(code(reject(request, "a           "))).as("padding does not count").isEqualTo("VALIDATION_FAILED");
        assertThat(reject(request, "x".repeat(501)).status()).isEqualTo(400);
        assertThat(post("/api/v1/approval-requests/" + request + "/reject", "{}").status()).isEqualTo(400);
        assertThat(requestStatus(request)).isEqualTo("PENDING");

        assertThat(reject(request, REASON).jsonBody().get("decision").get("reason").asString()).isEqualTo(REASON);
        assertThat(auditText(invoiceId("AP-000004"))).contains("with a reason").doesNotContain("Unit price");
    }

    @Test
    void anAssignedRequestIsDecidedOnlyByItsApprover() {
        Response submitted = submit(invoiceId("AP-000001"), actor(APPROVER));
        assertThat(submitted.status()).isEqualTo(201);
        String request = submitted.jsonBody().get("id").asString();
        assertThat(submitted.jsonBody().get("assignedApprover").get("displayName").asString()).isEqualTo("Sam Rivera");

        as(MANAGER);
        Response manager = approve(request);
        assertThat(manager.status()).isEqualTo(403);
        assertThat(code(manager)).isEqualTo("NOT_ASSIGNED_APPROVER");
        assertThat(get("/api/v1/approval-requests/" + request).jsonBody().get("blockedReason").asString())
                .isEqualTo("ASSIGNED_TO_OTHER");

        as(APPROVER);
        assertThat(approve(request).status()).isEqualTo(200);
    }

    @Test
    void anInvalidApproverIsRefusedBeforeMatchingRuns() {
        String ap1 = invoiceId("AP-000001");
        UUID jordan = actor(CLERK);
        int before = runCount(ap1);

        assertThat(code(submit(ap1, jordan))).as("self").isEqualTo("INVALID_APPROVER");
        assertThat(code(submit(ap1, UUID.randomUUID()))).as("unknown").isEqualTo("INVALID_APPROVER");
        as(MANAGER);
        assertThat(code(submit(ap1, jordan))).as("not an approver").isEqualTo("INVALID_APPROVER");

        assertThat(runCount(ap1)).isEqualTo(before);
        assertThat(invoiceStatus(ap1)).isEqualTo("DRAFT");
    }

    @Test
    void rolesAreEnforcedOnEveryAction() {
        String ap1 = invoiceId("AP-000001");
        String request = requestId("AP-000004");

        assertThat(approve(request).status()).as("clerk approves").isEqualTo(403);
        assertThat(reject(request, REASON).status()).as("clerk rejects").isEqualTo(403);

        as(APPROVER);
        assertThat(submit(ap1, null).status()).as("approver submits").isEqualTo(403);
        assertThat(post("/api/v1/invoices/" + ap1 + "/revise", null).status()).isEqualTo(403);
        assertThat(post("/api/v1/invoices/" + ap1 + "/payment-ready", null).status()).isEqualTo(403);
        assertThat(requestStatus(request)).isEqualTo("PENDING");
        assertThat(invoiceStatus(ap1)).isEqualTo("DRAFT");
    }

    // --- revise and payment-ready ---

    @Test
    void aRejectedInvoiceIsRevisedAndResubmittedWithItsHistoryKept() {
        String ap4 = invoiceId("AP-000004");
        assertThat(code(post("/api/v1/invoices/" + ap4 + "/revise", null))).as("pending").isEqualTo("INVALID_STATE");
        as(APPROVER);
        assertThat(reject(requestId("AP-000004"), REASON).status()).isEqualTo(200);
        assertThat(invoiceStatus(ap4)).isEqualTo("REJECTED");

        as(CLERK);
        JsonNode revised = post("/api/v1/invoices/" + ap4 + "/revise", null).jsonBody();
        assertThat(revised.get("status").asString()).isEqualTo("DRAFT");
        assertThat(revised.get("revision").asInt()).isEqualTo(2);
        assertThat(revised.get("matchStatus").asString()).isEqualTo("OUTDATED");
        assertThat(code(post("/api/v1/invoices/" + ap4 + "/revise", null))).as("twice").isEqualTo("INVALID_STATE");

        Response discard = api.send("DELETE", "/api/v1/invoices/" + ap4, session.token(), session.csrfToken(), null);
        assertThat(discard.status()).as("approval history must stay").isEqualTo(409);
        assertThat(code(discard)).isEqualTo("INVALID_STATE");

        Response again = submit(ap4, null);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.jsonBody().get("invoiceRevision").asInt()).isEqualTo(2);
        JsonNode history = get("/api/v1/approval-requests?status=ALL&invoiceId=" + ap4).jsonBody().get("items");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).get("status").asString()).isEqualTo("REJECTED");
        assertThat(history.get(0).get("decision").get("reason").asString()).isEqualTo(REASON);
        assertThat(history.get(1).get("status").asString()).isEqualTo("PENDING");
        assertThat(auditActions(ap4)).containsExactly("INVOICE_REJECTED", "INVOICE_REVISED", "INVOICE_SUBMITTED");
    }

    @Test
    void paymentReadyIsAStatusOfApprovedInvoicesOnlyAndFinal() {
        String ap4 = invoiceId("AP-000004");
        assertThat(code(post("/api/v1/invoices/" + ap4 + "/payment-ready", null))).as("pending")
                .isEqualTo("INVALID_STATE");
        as(APPROVER);
        assertThat(approve(requestId("AP-000004")).status()).isEqualTo(200);

        as(CLERK);
        JsonNode ready = post("/api/v1/invoices/" + ap4 + "/payment-ready", null).jsonBody();
        assertThat(ready.get("status").asString()).isEqualTo("PAYMENT_READY");
        assertThat(ready.get("paymentReadyAt").isNull()).isFalse();
        assertThat(jdbc.queryForObject("SELECT payment_ready_by_actor_id FROM invoices WHERE id = ?::uuid",
                UUID.class, ap4)).isEqualTo(actor(CLERK));
        assertThat(code(post("/api/v1/invoices/" + ap4 + "/payment-ready", null))).isEqualTo("INVALID_STATE");
        assertThat(code(post("/api/v1/invoices/" + ap4 + "/revise", null))).isEqualTo("INVALID_STATE");
        assertThat(auditActions(ap4)).containsExactly("INVOICE_APPROVED", "INVOICE_PAYMENT_READY");
    }

    @Test
    void aWorkspaceWithDecisionsCanStillBeDeletedAsAWhole() {
        as(APPROVER);
        assertThat(approve(requestId("AP-000004")).status()).isEqualTo(200);
        assertThat(reject(requestId("AP-000005"), REASON).status()).isEqualTo(200);

        assertThat(jdbc.update("DELETE FROM demo_workspaces WHERE id = ?", workspace)).isEqualTo(1);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_decisions WHERE workspace_id = ?",
                Integer.class, workspace)).isZero();
    }

    // --- concurrency ---

    /**
     * Two different approvers decide the same request at once. A browser session has one identity at a time, so this
     * calls the service directly with the two principals.
     */
    @Test
    void concurrentDecisionsByTwoApproversEndInExactlyOne() throws Exception {
        UUID request = UUID.fromString(requestId("AP-000004"));
        DemoPrincipal sam = principal(APPROVER, Set.of(DemoRole.APPROVER));
        DemoPrincipal morgan = principal(MANAGER, Set.of(DemoRole.AP_CLERK, DemoRole.APPROVER));

        List<String> outcomes = race(
                () -> decide(sam, () -> approvals.approve(sam, request, null)),
                () -> decide(morgan, () -> approvals.reject(morgan, request, REASON)));

        assertThat(outcomes).containsExactlyInAnyOrder("OK", "INVALID_STATE");
        assertThat(decisionCount(request.toString())).isEqualTo(1);
        String decision = jdbc.queryForObject("SELECT decision FROM approval_decisions WHERE approval_request_id = ?",
                String.class, request);
        assertThat(requestStatus(request.toString())).isEqualTo(decision);
        assertThat(invoiceStatus(invoiceId("AP-000004"))).isEqualTo(decision);
    }

    @Test
    void concurrentSubmissionsOnOneOrderCannotBothUseTheSameReceivedQuantity() throws Exception {
        String ap1 = invoiceId("AP-000001");
        String copy = createOnPo4("BP-2026-0901");

        List<Integer> statuses = race(() -> submit(ap1, null).status(), () -> submit(copy, null).status());

        assertThat(statuses).containsExactlyInAnyOrder(201, 422);
        assertThat(requestCount(ap1) + requestCount(copy)).isEqualTo(1);
    }

    @Test
    void theSameInvoiceSubmittedTwiceAtOnceCreatesOneRequest() throws Exception {
        String ap1 = invoiceId("AP-000001");

        List<Integer> statuses = race(() -> submit(ap1, null).status(), () -> submit(ap1, null).status());

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(requestCount(ap1)).isEqualTo(1);
    }

    @Test
    void discardingWhileSubmittingNeverDeletesASubmittedInvoice() throws Exception {
        String ap1 = invoiceId("AP-000001");

        List<Integer> statuses = race(() -> submit(ap1, null).status(),
                () -> api.send("DELETE", "/api/v1/invoices/" + ap1, session.token(), session.csrfToken(), null)
                        .status());

        if (statuses.get(0) == 201) {
            assertThat(statuses.get(1)).isEqualTo(409);
            assertThat(requestCount(ap1)).isEqualTo(1);
        }
        else {
            assertThat(statuses).containsExactly(404, 204);
            assertThat(requestCount(ap1)).isZero();
        }
    }

    // --- helpers ---

    /** Switches the session to another identity of the workspace (new token). */
    private void as(String title) {
        session = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", session.token(),
                session.csrfToken(), "{\"actorId\":\"" + actor(title) + "\"}"));
    }

    private UUID actor(String title) {
        return jdbc.queryForObject("SELECT id FROM demo_actors WHERE workspace_id = ? AND title = ?", UUID.class,
                workspace, title);
    }

    private DemoPrincipal principal(String title, Set<DemoRole> roles) {
        return new DemoPrincipal(UUID.randomUUID(), workspace, actor(title), roles, new byte[32]);
    }

    private static String decide(DemoPrincipal principal, Runnable decision) {
        SecurityContextHolder.setContext(new SecurityContextImpl(new DemoAuthentication(principal)));
        try {
            decision.run();
            return "OK";
        }
        catch (ApiException ex) {
            return ex.code();
        }
        finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** Runs both calls at the same moment; results in call order. */
    private static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> call : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
        finally {
            pool.shutdownNow();
        }
    }

    private Response submit(String invoiceId, UUID approver) {
        return post("/api/v1/invoices/" + invoiceId + "/submit",
                approver == null ? null : "{\"assignedApproverId\":\"" + approver + "\"}");
    }

    private Response approve(String requestId) {
        return post("/api/v1/approval-requests/" + requestId + "/approve", null);
    }

    private Response reject(String requestId, String reason) {
        return post("/api/v1/approval-requests/" + requestId + "/reject", "{\"reason\":\"" + reason + "\"}");
    }

    private Response post(String path, String json) {
        return api.send("POST", path, session.token(), session.csrfToken(), json);
    }

    private Response get(String path) {
        return api.send("GET", path, session.token(), null, null);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }

    private static List<String> references(JsonNode items) {
        List<String> references = new ArrayList<>();
        items.forEach(item -> references.add(item.get("invoice").get("reference").asString()));
        return references;
    }

    private static List<String> blockedReasons(JsonNode items) {
        List<String> reasons = new ArrayList<>();
        items.forEach(item -> reasons.add(item.get("blockedReason").asString()));
        return reasons;
    }

    /** A second invoice for all 8 hours of PO-000004 (like AP-000001, other supplier number). */
    private String createOnPo4(String number) {
        Response created = post("/api/v1/invoices", """
                {"supplierId":"%s","purchaseOrderId":"%s","invoiceNumber":"%s","invoiceDate":"2026-03-01",
                 "dueDate":"2026-03-31","currency":"USD","subtotalAmount":"760.00","taxAmount":"0.00",
                 "totalAmount":"760.00","lines":[{"purchaseOrderItemId":"%s","description":"On-site IT support",
                 "quantity":"8","unitPrice":"95.00"}]}""".formatted(
                one("SELECT supplier_id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?",
                        workspace, "PO-000004"),
                one("SELECT id::text FROM purchase_orders WHERE workspace_id = ? AND po_number = ?", workspace,
                        "PO-000004"),
                number,
                one("SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p"
                        + " ON p.id = i.purchase_order_id WHERE p.workspace_id = ? AND p.po_number = ?", workspace,
                        "PO-000004")));
        assertThat(created.status()).isEqualTo(201);
        return created.jsonBody().get("id").asString();
    }

    private void insertDecision(String request, UUID submittedBy, UUID decidedBy, String decision, String reason) {
        jdbc.update("INSERT INTO approval_decisions (id, workspace_id, approval_request_id, submitted_by_actor_id,"
                + " decided_by_actor_id, decision, reason, decided_at) VALUES (gen_random_uuid(), ?, ?::uuid, ?, ?, ?,"
                + " ?, now())", workspace, request, submittedBy, decidedBy, decision, reason);
    }

    private String invoiceId(String reference) {
        return one("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = ?", workspace, reference);
    }

    private String requestId(String reference) {
        return one("SELECT r.id::text FROM approval_requests r JOIN invoices i ON i.id = r.invoice_id"
                + " WHERE r.workspace_id = ? AND i.reference = ?", workspace, reference);
    }

    private String invoiceStatus(String id) {
        return one("SELECT status FROM invoices WHERE id = ?::uuid", id);
    }

    private String matchStatus(String id) {
        return one("SELECT match_status FROM invoices WHERE id = ?::uuid", id);
    }

    private String requestStatus(String id) {
        return one("SELECT status FROM approval_requests WHERE id = ?::uuid", id);
    }

    private String one(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private int runCount(String invoiceId) {
        return count("SELECT count(*) FROM matching_runs WHERE invoice_id = ?::uuid", invoiceId);
    }

    private int requestCount(String invoiceId) {
        return count("SELECT count(*) FROM approval_requests WHERE invoice_id = ?::uuid", invoiceId);
    }

    private int decisionCount(String requestId) {
        return count("SELECT count(*) FROM approval_decisions WHERE approval_request_id = ?::uuid", requestId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private List<String> auditActions(String invoiceId) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_type = 'INVOICE'"
                + " AND entity_id = ?::uuid ORDER BY occurred_at, seq", String.class, invoiceId);
    }

    /** Everything the audit stored about the invoice, as text. */
    private String auditText(String invoiceId) {
        return one("SELECT string_agg(a::text, ' ') FROM audit_logs a WHERE entity_id = ?::uuid", invoiceId);
    }
}
