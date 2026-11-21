package com.finpilot.invoice.persistence;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;

import jakarta.persistence.LockModeType;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface InvoiceRepository extends Repository<InvoiceEntity, UUID> {

    InvoiceEntity saveAndFlush(InvoiceEntity invoice);

    InvoiceEntity save(InvoiceEntity invoice);

    Optional<InvoiceEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    List<InvoiceEntity> findByWorkspaceIdAndIdIn(UUID workspaceId, Collection<UUID> ids);

    /**
     * Only the invoice's id and PO id, as values (no entity is loaded into the persistence context). Matching reads
     * this before locking the order, so the invoice entity is first loaded <em>under</em> its row lock and is never
     * stale.
     */
    @Query("SELECT i.id AS id, i.purchaseOrderId AS purchaseOrderId FROM InvoiceEntity i"
            + " WHERE i.workspaceId = :workspaceId AND i.id = :id")
    Optional<OrderLink> findOrderLinkByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

    interface OrderLink {
        UUID getId();

        UUID getPurchaseOrderId();
    }

    /** Same lookup with {@code SELECT … FOR UPDATE} (serialises uploads that count an invoice's documents). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM InvoiceEntity i WHERE i.workspaceId = :workspaceId AND i.id = :id")
    Optional<InvoiceEntity> findForUpdateByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

    /**
     * Quantity per PO line billed on invoices <em>other than</em> {@code excludeInvoiceId} that are submitted or later
     * (pending approval, approved, payment-ready): drafts do not reserve quantity (business-workflows §4, M7).
     */
    @Query("""
            SELECT item.purchaseOrderItemId AS purchaseOrderItemId, SUM(item.quantity) AS quantity
              FROM InvoiceItemEntity item JOIN item.invoice inv
             WHERE item.workspaceId = :workspaceId
               AND item.purchaseOrderItemId IN :poItemIds
               AND inv.id <> :excludeInvoiceId
               AND inv.status IN :statuses
             GROUP BY item.purchaseOrderItemId
            """)
    List<BilledQuantity> sumBilledByWorkspaceIdAndPurchaseOrderItems(@Param("workspaceId") UUID workspaceId,
            @Param("poItemIds") Collection<UUID> poItemIds, @Param("excludeInvoiceId") UUID excludeInvoiceId,
            @Param("statuses") Collection<InvoiceStatus> statuses);

    /**
     * WF-24: a receipt on the order makes the latest result of its drafts outdated. A bulk update that also bumps the
     * version, so an edit form opened before the receipt reports a conflict instead of silently overwriting.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE InvoiceEntity i
               SET i.matchStatus = com.finpilot.invoice.domain.MatchStatus.OUTDATED, i.version = i.version + 1
             WHERE i.workspaceId = :workspaceId
               AND i.purchaseOrderId = :purchaseOrderId
               AND i.status = com.finpilot.invoice.domain.InvoiceStatus.DRAFT
               AND i.matchStatus IN (com.finpilot.invoice.domain.MatchStatus.MATCHED,
                                     com.finpilot.invoice.domain.MatchStatus.EXCEPTION)
            """)
    int markOutdatedByWorkspaceIdAndPurchaseOrderId(@Param("workspaceId") UUID workspaceId,
            @Param("purchaseOrderId") UUID purchaseOrderId);

    interface BilledQuantity {
        UUID getPurchaseOrderItemId();

        BigDecimal getQuantity();
    }

    /** Discards a draft; its lines go with it (cascade). */
    long deleteByWorkspaceIdAndId(UUID workspaceId, UUID id);

    /**
     * Other non-rejected invoices with the same supplier and normalised number (drafts included): the duplicate
     * warning now, rule M10 in matching later.
     */
    @Query("""
            SELECT i FROM InvoiceEntity i
             WHERE i.workspaceId = :workspaceId
               AND i.supplierId = :supplierId
               AND i.supplierInvoiceNumberNormalized = :normalized
               AND i.status <> com.finpilot.invoice.domain.InvoiceStatus.REJECTED
               AND i.id <> :excludeId
             ORDER BY i.reference
            """)
    List<InvoiceEntity> findPossibleDuplicatesByWorkspaceId(@Param("workspaceId") UUID workspaceId,
            @Param("supplierId") UUID supplierId, @Param("normalized") String normalized,
            @Param("excludeId") UUID excludeId);

    /** {@code pattern}: lower-case LIKE on reference or supplier number, {@code !} escapes ({@code "%"} = any). */
    @Query("""
            SELECT i FROM InvoiceEntity i
             WHERE i.workspaceId = :workspaceId
               AND i.status IN :statuses
               AND i.matchStatus IN :matchStatuses
               AND (LOWER(i.reference) LIKE :pattern ESCAPE '!'
                    OR LOWER(i.supplierInvoiceNumber) LIKE :pattern ESCAPE '!')
            """)
    Page<InvoiceEntity> findByWorkspaceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("statuses") Collection<InvoiceStatus> statuses,
            @Param("matchStatuses") Collection<MatchStatus> matchStatuses, @Param("pattern") String pattern,
            Pageable pageable);

    @Query("""
            SELECT i FROM InvoiceEntity i
             WHERE i.workspaceId = :workspaceId
               AND i.supplierId = :supplierId
               AND i.status IN :statuses
               AND i.matchStatus IN :matchStatuses
               AND (LOWER(i.reference) LIKE :pattern ESCAPE '!'
                    OR LOWER(i.supplierInvoiceNumber) LIKE :pattern ESCAPE '!')
            """)
    Page<InvoiceEntity> findByWorkspaceIdAndSupplierIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("supplierId") UUID supplierId, @Param("statuses") Collection<InvoiceStatus> statuses,
            @Param("matchStatuses") Collection<MatchStatus> matchStatuses, @Param("pattern") String pattern,
            Pageable pageable);

    /** Line counts and Σ line amounts for a page of invoices in one query (no N+1). */
    @Query("""
            SELECT i.invoice.id AS invoiceId, SUM(i.lineAmount) AS linesTotal, COUNT(i) AS lineCount
              FROM InvoiceItemEntity i
             WHERE i.workspaceId = :workspaceId AND i.invoice.id IN :ids
             GROUP BY i.invoice.id
            """)
    List<InvoiceLineTotals> sumLinesByWorkspaceIdAndInvoiceIds(@Param("workspaceId") UUID workspaceId,
            @Param("ids") Collection<UUID> ids);

    interface InvoiceLineTotals {
        UUID getInvoiceId();

        BigDecimal getLinesTotal();

        long getLineCount();
    }
}
