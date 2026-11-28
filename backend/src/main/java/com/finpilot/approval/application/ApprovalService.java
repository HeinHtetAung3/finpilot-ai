package com.finpilot.approval.application;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.approval.persistence.ApprovalDecisionEntity;
import com.finpilot.approval.persistence.ApprovalDecisionRepository;
import com.finpilot.approval.persistence.ApprovalRequestEntity;
import com.finpilot.approval.persistence.ApprovalRequestRepository;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.money.Money;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.GlobalExceptionHandler.FieldViolation;
import com.finpilot.demo.application.ActorDirectory;
import com.finpilot.demo.application.ActorDirectory.ActorName;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.invoice.application.InvoiceWorkflow;
import com.finpilot.invoice.application.InvoiceWorkflow.WorkflowInvoice;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.matching.application.MatchingService;
import com.finpilot.matching.application.MatchingViews;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;

/**
 * Submission and the approval decision (BR-09, business-workflows §3.6, WF-50..WF-54).
 *
 * <p><b>Submit</b> re-runs matching with trigger SUBMIT inside the same transaction (WF-61), under the locks
 * <b>purchase order → invoice</b> that matching takes, so the received and billed quantities it saw cannot change
 * before the invoice reserves them. Only a MATCHED run with no open exception creates the request. A failed submission
 * still commits its run (the evidence of why it was blocked) and returns {@link SubmitOutcome#blocked}.
 *
 * <p><b>Decide</b> locks <b>invoice → request</b>, then enforces in this order: still pending (else 409
 * INVALID_STATE), maker-checker (decider ≠ submitter, else 409 SELF_APPROVAL_NOT_ALLOWED; also a database CHECK) and
 * routing (only the assigned approver, when one is set). Decisions are immutable.
 *
 * <p>Nothing here is decided by AI: matching is deterministic code and every decision is a human identity's action.
 */
@Service
public class ApprovalService {

    static final String ENTITY_TYPE = "INVOICE";
    static final Set<String> STATUSES = Set.of(ApprovalRequestEntity.PENDING, ApprovalRequestEntity.APPROVED,
            ApprovalRequestEntity.REJECTED);

    private final ApprovalRequestRepository requests;
    private final ApprovalDecisionRepository decisions;
    private final InvoiceWorkflow invoices;
    private final MatchingService matching;
    private final ActorDirectory actors;
    private final AuditService audit;
    private final Clock clock;

    public ApprovalService(ApprovalRequestRepository requests, ApprovalDecisionRepository decisions,
            InvoiceWorkflow invoices, MatchingService matching, ActorDirectory actors, AuditService audit,
            Clock clock) {
        this.requests = requests;
        this.decisions = decisions;
        this.invoices = invoices;
        this.matching = matching;
        this.actors = actors;
        this.audit = audit;
        this.clock = clock;
    }

    // --- submission ---

    /**
     * Submits a draft for approval. {@code assignedApproverId} optionally routes the request to one approver of the
     * workspace (D-I1); it is validated before matching runs, so an invalid choice records no run.
     */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public SubmitOutcome submit(DemoPrincipal principal, UUID invoiceId, UUID assignedApproverId) {
        UUID workspace = principal.workspaceId();
        if (assignedApproverId != null) {
            if (assignedApproverId.equals(principal.actorId())) {
                throw ApiException.unprocessable("INVALID_APPROVER", "You cannot assign your own submission to "
                        + "yourself: the approver must be a different identity.")
                        .withErrors(List.of(new FieldViolation("assignedApproverId", "is the submitter")));
            }
            if (!actors.hasRole(workspace, assignedApproverId, DemoRole.APPROVER.name())) {
                throw ApiException.unprocessable("INVALID_APPROVER",
                        "The selected approver does not exist in this workspace or cannot approve.")
                        .withErrors(List.of(new FieldViolation("assignedApproverId", "is not an approver")));
            }
        }
        MatchingService.Executed executed = matching.execute(workspace, invoiceId, MatchingService.TRIGGER_SUBMIT,
                principal.actorId());
        MatchingViews.Detail evidence = matching.describe(workspace, executed);
        boolean matched = executed.result().matched();
        int openExceptions = executed.exceptions().openAfter();
        if (!matched || openExceptions > 0) {
            String code = matched ? "OPEN_EXCEPTIONS" : "MATCHING_FAILED";
            AuditEvent.Builder blocked = AuditEvent.of("INVOICE_SUBMISSION_BLOCKED", ENTITY_TYPE)
                    .entity(invoiceId, executed.invoiceReference())
                    .summary("Submission of " + executed.invoiceReference() + " blocked: matching run "
                            + executed.run().getRunNumber() + " found " + evidence.discrepancies().size()
                            + " discrepanc" + (evidence.discrepancies().size() == 1 ? "y" : "ies"));
            if (executed.previousStatus() != MatchStatus.valueOf(executed.run().getOutcome())) {
                blocked.change("matchStatus", executed.previousStatus(), executed.run().getOutcome());
            }
            audit.record(AuditActor.of(principal), blocked.build());
            return SubmitOutcome.blocked(code, evidence);
        }
        Submitted submitted = createRequest(workspace, invoiceId, executed, principal.actorId(),
                assignedApproverId);
        AuditEvent.Builder event = AuditEvent.of("INVOICE_SUBMITTED", ENTITY_TYPE)
                .entity(invoiceId, submitted.invoice().reference())
                .summary("Invoice " + submitted.invoice().reference() + " (revision "
                        + submitted.invoice().revision() + ", " + submitted.invoice().currency() + " "
                        + Money.formatAmount(submitted.invoice().totalAmount()) + ") submitted for approval after "
                        + "matching run " + executed.run().getRunNumber() + " matched")
                .change("status", "DRAFT", "PENDING_APPROVAL");
        if (executed.previousStatus() != MatchStatus.MATCHED) {
            event.change("matchStatus", executed.previousStatus(), MatchStatus.MATCHED);
        }
        if (assignedApproverId != null) {
            event.change("assignedApprover", null, actorLabel(workspace, assignedApproverId));
        }
        audit.record(AuditActor.of(principal), event.build());
        return SubmitOutcome.submitted(get(workspace, principal, submitted.request().getId()));
    }

    /**
     * Seed data (Phase 8 scenario): submits as a seeded identity through the same matching and request rules, without
     * an audit event (the seed is audited as a whole). Fails loudly if the seeded invoice does not match.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID submitForSeed(UUID workspaceId, UUID invoiceId, UUID submitterActorId) {
        MatchingService.Executed executed = matching.execute(workspaceId, invoiceId, MatchingService.TRIGGER_SUBMIT,
                submitterActorId);
        if (!executed.result().matched() || executed.exceptions().openAfter() > 0) {
            throw new IllegalStateException("Seed invoice " + executed.invoiceReference() + " does not match");
        }
        return createRequest(workspaceId, invoiceId, executed, submitterActorId, null).request().getId();
    }

    /**
     * Seed data (seed v8): decides a seeded request as a seeded identity, through the same state and maker-checker
     * rules as {@link #approve} and {@link #reject}, without an audit event. Fails loudly on a seed mistake.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void decideForSeed(UUID workspaceId, UUID requestId, UUID deciderActorId, boolean approved,
            String reason) {
        ApprovalRequestEntity request = requests.findForUpdateByWorkspaceIdAndId(workspaceId, requestId)
                .orElseThrow();
        if (request.getSubmittedByActorId().equals(deciderActorId)) {
            throw new IllegalStateException("A seeded decision must come from someone other than the submitter");
        }
        invoices.lockForDecision(workspaceId, request.getInvoiceId());
        Instant now = clock.instant();
        request.decide(approved, now);
        requests.saveAndFlush(request);
        decisions.saveAndFlush(ApprovalDecisionEntity.of(request, deciderActorId, approved, reason, now));
        invoices.recordDecision(workspaceId, request.getInvoiceId(), approved, deciderActorId);
    }

    private Submitted createRequest(UUID workspace, UUID invoiceId, MatchingService.Executed executed,
            UUID submitterId, UUID assignedApproverId) {
        WorkflowInvoice invoice = invoices.submit(workspace, invoiceId, submitterId);
        ApprovalRequestEntity request = requests.saveAndFlush(ApprovalRequestEntity.submit(workspace, invoiceId,
                invoice.revision(), executed.run().getId(), submitterId, assignedApproverId, executed.run()
                        .getCheckedAt()));
        return new Submitted(request, invoice);
    }

    private record Submitted(ApprovalRequestEntity request, WorkflowInvoice invoice) {
    }

    // --- decisions ---

    @Transactional
    @PreAuthorize(Roles.APPROVER)
    public Detail approve(DemoPrincipal principal, UUID requestId, String comment) {
        return decide(principal, requestId, true, blankToNull(comment));
    }

    @Transactional
    @PreAuthorize(Roles.APPROVER)
    public Detail reject(DemoPrincipal principal, UUID requestId, String reason) {
        String trimmed = blankToNull(reason);
        if (trimmed == null || trimmed.length() < 10 || trimmed.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "A rejection needs a reason of 10 to 500 characters.")
                    .withErrors(List.of(new FieldViolation("reason", "must be 10 to 500 characters")));
        }
        return decide(principal, requestId, false, trimmed);
    }

    private Detail decide(DemoPrincipal principal, UUID requestId, boolean approved, String reason) {
        UUID workspace = principal.workspaceId();
        UUID invoiceId = requests.findInvoiceLinkByWorkspaceIdAndId(workspace, requestId)
                .orElseThrow(() -> ApiException.notFound("Approval request")).getInvoiceId();
        invoices.lockForDecision(workspace, invoiceId);
        ApprovalRequestEntity request = requests.findForUpdateByWorkspaceIdAndId(workspace, requestId)
                .orElseThrow(() -> ApiException.notFound("Approval request"));
        if (!request.isPending()) {
            throw ApiException.conflict("INVALID_STATE", "This request was already "
                    + request.getStatus().toLowerCase() + "; a decision cannot be changed.");
        }
        if (request.getSubmittedByActorId().equals(principal.actorId())) {
            throw ApiException.conflict("SELF_APPROVAL_NOT_ALLOWED",
                    "You submitted this invoice, so a different approver must decide it (maker-checker).");
        }
        if (request.getAssignedApproverActorId() != null
                && !request.getAssignedApproverActorId().equals(principal.actorId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ASSIGNED_APPROVER",
                    "This request is assigned to another approver.");
        }
        Instant now = clock.instant();
        request.decide(approved, now);
        requests.saveAndFlush(request);
        decisions.saveAndFlush(ApprovalDecisionEntity.of(request, principal.actorId(), approved, reason, now));
        WorkflowInvoice invoice = invoices.recordDecision(workspace, invoiceId, approved, principal.actorId());

        AuditEvent.Builder event = AuditEvent.of(approved ? "INVOICE_APPROVED" : "INVOICE_REJECTED", ENTITY_TYPE)
                .entity(invoiceId, invoice.reference())
                .summary("Invoice " + invoice.reference() + " (revision " + invoice.revision() + ") "
                        + (approved ? "approved" : "rejected")
                        // The free text stays on the immutable decision; the audit only says it exists (BR-10).
                        + (reason == null ? "" : approved ? " with a comment (" + reason.length() + " characters)"
                                : " with a reason (" + reason.length() + " characters)"))
                .change("status", "PENDING_APPROVAL", approved ? "APPROVED" : "REJECTED");
        audit.record(AuditActor.of(principal), event.build());
        return get(workspace, principal, requestId);
    }

    // --- reads ---

    /** The queue; {@code status} null = all statuses. Every identity of the workspace may read it. */
    @Transactional(readOnly = true)
    public Page<Summary> list(DemoPrincipal principal, String status, UUID invoiceId, Pageable pageable) {
        UUID workspace = principal.workspaceId();
        Set<String> statuses = status == null ? STATUSES : Set.of(status);
        Page<ApprovalRequestEntity> page = invoiceId == null
                ? requests.findByWorkspaceIdFiltered(workspace, statuses, pageable)
                : requests.findByWorkspaceIdAndInvoiceIdFiltered(workspace, invoiceId, statuses, pageable);
        List<ApprovalRequestEntity> content = page.getContent();
        Map<UUID, WorkflowInvoice> invoiceById = invoices.summaries(workspace,
                content.stream().map(ApprovalRequestEntity::getInvoiceId).collect(Collectors.toSet()));
        Map<UUID, ApprovalDecisionEntity> decisionByRequest = decisionsOf(workspace, content);
        Map<UUID, ActorName> names = names(workspace, content, decisionByRequest.values());
        return page.map(r -> summary(principal, r, invoiceById.get(r.getInvoiceId()),
                decisionByRequest.get(r.getId()), names));
    }

    /** Request, invoice summary, the SUBMIT run as evidence, and the decision. */
    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID requestId) {
        return get(principal.workspaceId(), principal, requestId);
    }

    private Detail get(UUID workspace, DemoPrincipal principal, UUID requestId) {
        ApprovalRequestEntity r = requests.findByWorkspaceIdAndId(workspace, requestId)
                .orElseThrow(() -> ApiException.notFound("Approval request"));
        WorkflowInvoice invoice = invoices.summaries(workspace, Set.of(r.getInvoiceId())).get(r.getInvoiceId());
        Map<UUID, ApprovalDecisionEntity> decision = decisionsOf(workspace, List.of(r));
        Map<UUID, ActorName> names = names(workspace, List.of(r), decision.values());
        return new Detail(summary(principal, r, invoice, decision.get(r.getId()), names),
                matching.get(principal, r.getMatchingRunId()));
    }

    private Map<UUID, ApprovalDecisionEntity> decisionsOf(UUID workspace, List<ApprovalRequestEntity> content) {
        if (content.isEmpty()) {
            return Map.of();
        }
        return decisions.findByWorkspaceIdAndApprovalRequestIdIn(workspace,
                        content.stream().map(ApprovalRequestEntity::getId).toList()).stream()
                .collect(Collectors.toMap(ApprovalDecisionEntity::getApprovalRequestId, Function.identity()));
    }

    private Map<UUID, ActorName> names(UUID workspace, List<ApprovalRequestEntity> content,
            java.util.Collection<ApprovalDecisionEntity> decided) {
        Set<UUID> ids = new HashSet<>();
        content.forEach(r -> {
            ids.add(r.getSubmittedByActorId());
            if (r.getAssignedApproverActorId() != null) {
                ids.add(r.getAssignedApproverActorId());
            }
        });
        decided.forEach(d -> ids.add(d.getDecidedByActorId()));
        return actors.names(workspace, ids);
    }

    private static Summary summary(DemoPrincipal principal, ApprovalRequestEntity r, WorkflowInvoice invoice,
            ApprovalDecisionEntity d, Map<UUID, ActorName> names) {
        Decision decision = d == null ? null
                : new Decision(d.getDecision(), actor(names, d.getDecidedByActorId()), d.getReason(),
                        d.getDecidedAt());
        return new Summary(r.getId(), r.getStatus(), invoice, r.getInvoiceRevision(), r.getMatchingRunId(),
                actor(names, r.getSubmittedByActorId()), actor(names, r.getAssignedApproverActorId()),
                r.getSubmittedAt(), r.getDecidedAt(), decision, blockedReason(principal, r));
    }

    /**
     * Why the current identity may not decide this request, or {@code null} if it may. Display only: the decision
     * endpoints enforce the same rules on the server.
     */
    static String blockedReason(DemoPrincipal principal, ApprovalRequestEntity r) {
        if (!r.isPending()) {
            return "DECIDED";
        }
        if (!principal.hasRole(DemoRole.APPROVER)) {
            return "NOT_APPROVER";
        }
        if (r.getSubmittedByActorId().equals(principal.actorId())) {
            return "OWN_SUBMISSION";
        }
        if (r.getAssignedApproverActorId() != null
                && !r.getAssignedApproverActorId().equals(principal.actorId())) {
            return "ASSIGNED_TO_OTHER";
        }
        return null;
    }

    private static Actor actor(Map<UUID, ActorName> names, UUID id) {
        if (id == null) {
            return null;
        }
        ActorName name = names.get(id);
        return name == null ? null : new Actor(id, name.displayName(), name.title());
    }

    private String actorLabel(UUID workspace, UUID actorId) {
        ActorName name = actors.names(workspace, Set.of(actorId)).get(actorId);
        return name == null ? actorId.toString() : name.displayName();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // --- views ---

    public record Actor(UUID id, String displayName, String title) {
    }

    public record Decision(String decision, Actor decidedBy, String reason, Instant decidedAt) {
    }

    /** {@code blockedReason}: null when the current identity may decide; otherwise why not (display only). */
    public record Summary(UUID id, String status, WorkflowInvoice invoice, int invoiceRevision, UUID matchingRunId,
            Actor submittedBy, Actor assignedApprover, Instant submittedAt, Instant decidedAt, Decision decision,
            String blockedReason) {
    }

    public record Detail(Summary request, MatchingViews.Detail evidence) {
    }

    /** Result of a submission: either the new request, or the code and matching result that blocked it. */
    public record SubmitOutcome(Detail submitted, String blockedCode, MatchingViews.Detail blockedBy) {

        static SubmitOutcome submitted(Detail detail) {
            return new SubmitOutcome(Objects.requireNonNull(detail), null, null);
        }

        static SubmitOutcome blocked(String code, MatchingViews.Detail result) {
            return new SubmitOutcome(null, code, result);
        }

        public boolean isSubmitted() {
            return submitted != null;
        }
    }
}
