package com.finpilot.approval.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * The single, immutable decision on an approval request (WF-51). It carries a copy of the submitter so the database
 * can prove maker-checker itself: a composite FK checks the copy, a CHECK forbids decider = submitter (WF-52).
 */
@Entity
@Immutable
@Table(name = "approval_decisions")
public class ApprovalDecisionEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "approval_request_id", nullable = false, updatable = false)
    private UUID approvalRequestId;

    @Column(name = "submitted_by_actor_id", nullable = false, updatable = false)
    private UUID submittedByActorId;

    @Column(name = "decided_by_actor_id", nullable = false, updatable = false)
    private UUID decidedByActorId;

    @Column(name = "decision", nullable = false, updatable = false, length = 20)
    private String decision;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    @Transient
    private boolean isNew = true;

    protected ApprovalDecisionEntity() {
    }

    public static ApprovalDecisionEntity of(ApprovalRequestEntity request, UUID decidedByActorId, boolean approved,
            String reason, Instant now) {
        ApprovalDecisionEntity d = new ApprovalDecisionEntity();
        d.id = UUID.randomUUID();
        d.workspaceId = request.getWorkspaceId();
        d.approvalRequestId = request.getId();
        d.submittedByActorId = request.getSubmittedByActorId();
        d.decidedByActorId = Objects.requireNonNull(decidedByActorId);
        d.decision = approved ? ApprovalRequestEntity.APPROVED : ApprovalRequestEntity.REJECTED;
        d.reason = reason;
        d.decidedAt = now;
        return d;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getApprovalRequestId() {
        return approvalRequestId;
    }

    public UUID getSubmittedByActorId() {
        return submittedByActorId;
    }

    public UUID getDecidedByActorId() {
        return decidedByActorId;
    }

    public String getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
