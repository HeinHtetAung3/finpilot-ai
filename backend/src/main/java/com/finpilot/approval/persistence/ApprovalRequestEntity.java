package com.finpilot.approval.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * One submission of one invoice revision for approval (business-workflows §3.6). It points at the SUBMIT matching run
 * as frozen evidence. {@code PENDING → APPROVED | REJECTED} once; the decision itself is an immutable
 * {@link ApprovalDecisionEntity}.
 */
@Entity
@Table(name = "approval_requests")
public class ApprovalRequestEntity {

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "invoice_revision", nullable = false, updatable = false)
    private int invoiceRevision;

    @Column(name = "matching_run_id", nullable = false, updatable = false)
    private UUID matchingRunId;

    @Column(name = "submitted_by_actor_id", nullable = false, updatable = false)
    private UUID submittedByActorId;

    @Column(name = "assigned_approver_actor_id", updatable = false)
    private UUID assignedApproverActorId;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ApprovalRequestEntity() {
    }

    public static ApprovalRequestEntity submit(UUID workspaceId, UUID invoiceId, int invoiceRevision,
            UUID matchingRunId, UUID submittedByActorId, UUID assignedApproverActorId, Instant now) {
        if (Objects.equals(submittedByActorId, assignedApproverActorId)) {
            throw new IllegalArgumentException("The assigned approver cannot be the submitter");
        }
        ApprovalRequestEntity r = new ApprovalRequestEntity();
        r.id = UUID.randomUUID();
        r.workspaceId = Objects.requireNonNull(workspaceId);
        r.invoiceId = Objects.requireNonNull(invoiceId);
        r.invoiceRevision = invoiceRevision;
        r.matchingRunId = Objects.requireNonNull(matchingRunId);
        r.submittedByActorId = Objects.requireNonNull(submittedByActorId);
        r.assignedApproverActorId = assignedApproverActorId;
        r.submittedAt = now;
        r.status = PENDING;
        return r;
    }

    /** WF-51: a request is decided exactly once. */
    public void decide(boolean approved, Instant now) {
        if (!isPending()) {
            throw new IllegalStateException("This request was already decided");
        }
        status = approved ? APPROVED : REJECTED;
        decidedAt = now;
    }

    public boolean isPending() {
        return PENDING.equals(status);
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public int getInvoiceRevision() {
        return invoiceRevision;
    }

    public UUID getMatchingRunId() {
        return matchingRunId;
    }

    public UUID getSubmittedByActorId() {
        return submittedByActorId;
    }

    public UUID getAssignedApproverActorId() {
        return assignedApproverActorId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public String getStatus() {
        return status;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
