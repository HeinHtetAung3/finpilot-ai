package com.finpilot.approval.persistence;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface ApprovalRequestRepository extends Repository<ApprovalRequestEntity, UUID> {

    ApprovalRequestEntity saveAndFlush(ApprovalRequestEntity request);

    Optional<ApprovalRequestEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    /**
     * Only the request's invoice id, as a value: a decision locks the invoice first (lock order invoice → request), so
     * the request entity is first loaded <em>under</em> its own lock and is never stale.
     */
    @Query("SELECT r.invoiceId AS invoiceId FROM ApprovalRequestEntity r"
            + " WHERE r.workspaceId = :workspaceId AND r.id = :id")
    Optional<InvoiceLink> findInvoiceLinkByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

    interface InvoiceLink {
        UUID getInvoiceId();
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ApprovalRequestEntity r WHERE r.workspaceId = :workspaceId AND r.id = :id")
    Optional<ApprovalRequestEntity> findForUpdateByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

    /** The approval queue; optional filters are passed as "any" sets. */
    @Query("""
            SELECT r FROM ApprovalRequestEntity r
             WHERE r.workspaceId = :workspaceId AND r.status IN :statuses
            """)
    Page<ApprovalRequestEntity> findByWorkspaceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("statuses") Collection<String> statuses, Pageable pageable);

    @Query("""
            SELECT r FROM ApprovalRequestEntity r
             WHERE r.workspaceId = :workspaceId AND r.invoiceId = :invoiceId AND r.status IN :statuses
            """)
    Page<ApprovalRequestEntity> findByWorkspaceIdAndInvoiceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("invoiceId") UUID invoiceId, @Param("statuses") Collection<String> statuses, Pageable pageable);
}
