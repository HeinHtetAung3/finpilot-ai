package com.finpilot.approval.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.approval.application.ApprovalService;
import com.finpilot.common.money.Money;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.invoice.application.InvoiceWorkflow.WorkflowInvoice;
import com.finpilot.matching.api.MatchingController.MatchingResultResponse;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/**
 * Submission and approval endpoints (docs/api-design.md §3.9). Submitting needs AP_CLERK, deciding needs APPROVER
 * (both enforced in the service); the queue is readable by every identity of the workspace.
 */
@RestController
@RequestMapping("/api/v1")
public class ApprovalController {

    private static final Map<String, String> SORTABLE = Map.of("submittedAt", "submittedAt",
            "decidedAt", "decidedAt");

    private final ApprovalService approvals;

    public ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    /**
     * Re-runs matching and, if it matches, creates the pending request (201). Otherwise 422 MATCHING_FAILED or
     * OPEN_EXCEPTIONS with the stored run as {@code matchingResult}; that run is committed (it is the evidence).
     */
    @PostMapping("/invoices/{id}/submit")
    public ResponseEntity<ApprovalRequestResponse> submit(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID id, @Valid @RequestBody(required = false) SubmitRequest request) {
        ApprovalService.SubmitOutcome outcome = approvals.submit(principal, id,
                request == null ? null : request.assignedApproverId());
        if (!outcome.isSubmitted()) {
            // Thrown after the service's transaction committed, so the blocking run stays recorded.
            throw ApiException.unprocessable(outcome.blockedCode(), "OPEN_EXCEPTIONS".equals(outcome.blockedCode())
                    ? "The invoice still has open exceptions; correct the data and submit again."
                    : "Matching found blocking discrepancies, so the invoice was not submitted. Correct the data "
                            + "and submit again.")
                    .withProperty("matchingResult", MatchingResultResponse.from(outcome.blockedBy()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ApprovalRequestResponse.from(outcome.submitted()));
    }

    /** Queue: {@code status} defaults to PENDING ({@code ALL} for every status), oldest first. */
    @GetMapping("/approval-requests")
    public PageResponse<ApprovalSummaryResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false, defaultValue = "PENDING") String status,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        if (!"ALL".equals(status) && !Set.of("PENDING", "APPROVED", "REJECTED").contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "status must be one of PENDING, APPROVED, REJECTED, ALL.");
        }
        Pageable pageable = PageRequests.of(page, size, sort, SORTABLE, Sort.by(Sort.Order.asc("submittedAt")), "id");
        return PageResponse.from(approvals.list(principal, "ALL".equals(status) ? null : status, invoiceId,
                pageable), ApprovalSummaryResponse::from);
    }

    @GetMapping("/approval-requests/{id}")
    public ApprovalRequestResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return ApprovalRequestResponse.from(approvals.get(principal, id));
    }

    @PostMapping("/approval-requests/{id}/approve")
    public ApprovalRequestResponse approve(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody(required = false) ApproveRequest request) {
        return ApprovalRequestResponse.from(approvals.approve(principal, id,
                request == null ? null : request.comment()));
    }

    /** The reason (10–500 characters after trimming) is checked in the service, so whitespace cannot pad it. */
    @PostMapping("/approval-requests/{id}/reject")
    public ApprovalRequestResponse reject(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody RejectRequest request) {
        return ApprovalRequestResponse.from(approvals.reject(principal, id, request.reason()));
    }

    public record SubmitRequest(UUID assignedApproverId) {
    }

    public record ApproveRequest(@Size(max = 500) String comment) {
    }

    public record RejectRequest(@Size(max = 500) String reason) {
    }

    // --- responses ---

    public record ActorResponse(UUID id, String displayName, String title) {

        static ActorResponse of(ApprovalService.Actor a) {
            return a == null ? null : new ActorResponse(a.id(), a.displayName(), a.title());
        }
    }

    public record InvoiceSummaryResponse(UUID id, String reference, String status, int revision, String supplierName,
            String supplierInvoiceNumber, String currency, String totalAmount, LocalDate invoiceDate,
            LocalDate dueDate) {

        static InvoiceSummaryResponse of(WorkflowInvoice i) {
            return i == null ? null : new InvoiceSummaryResponse(i.id(), i.reference(), i.status(), i.revision(),
                    i.supplierName(), i.supplierInvoiceNumber(), i.currency(), amount(i.totalAmount()),
                    i.invoiceDate(), i.dueDate());
        }
    }

    public record DecisionResponse(String decision, ActorResponse decidedBy, String reason, Instant decidedAt) {

        static DecisionResponse of(ApprovalService.Decision d) {
            return d == null ? null
                    : new DecisionResponse(d.decision(), ActorResponse.of(d.decidedBy()), d.reason(), d.decidedAt());
        }
    }

    /** {@code canDecide}/{@code blockedReason} are hints for the screen; the decision endpoints enforce the rules. */
    public record ApprovalSummaryResponse(UUID id, String status, InvoiceSummaryResponse invoice, int invoiceRevision,
            UUID matchingRunId, ActorResponse submittedBy, ActorResponse assignedApprover, Instant submittedAt,
            Instant decidedAt, DecisionResponse decision, boolean canDecide, String blockedReason) {

        static ApprovalSummaryResponse from(ApprovalService.Summary s) {
            return new ApprovalSummaryResponse(s.id(), s.status(), InvoiceSummaryResponse.of(s.invoice()),
                    s.invoiceRevision(), s.matchingRunId(), ActorResponse.of(s.submittedBy()),
                    ActorResponse.of(s.assignedApprover()), s.submittedAt(), s.decidedAt(),
                    DecisionResponse.of(s.decision()), s.blockedReason() == null, s.blockedReason());
        }
    }

    /** The request with its evidence: the SUBMIT matching run, frozen at submission. */
    public record ApprovalRequestResponse(UUID id, String status, InvoiceSummaryResponse invoice, int invoiceRevision,
            ActorResponse submittedBy, ActorResponse assignedApprover, Instant submittedAt, Instant decidedAt,
            DecisionResponse decision, boolean canDecide, String blockedReason, MatchingResultResponse evidence) {

        static ApprovalRequestResponse from(ApprovalService.Detail d) {
            ApprovalService.Summary s = d.request();
            return new ApprovalRequestResponse(s.id(), s.status(), InvoiceSummaryResponse.of(s.invoice()),
                    s.invoiceRevision(), ActorResponse.of(s.submittedBy()), ActorResponse.of(s.assignedApprover()),
                    s.submittedAt(), s.decidedAt(), DecisionResponse.of(s.decision()), s.blockedReason() == null,
                    s.blockedReason(), MatchingResultResponse.from(d.evidence()));
        }
    }

    private static String amount(BigDecimal value) {
        return value == null ? null : Money.formatAmount(value);
    }
}
