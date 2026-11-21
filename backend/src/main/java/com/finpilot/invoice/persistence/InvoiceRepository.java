package com.finpilot.invoice.persistence;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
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

    /** Same lookup with {@code SELECT … FOR UPDATE} (serialises uploads that count an invoice's documents). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM InvoiceEntity i WHERE i.workspaceId = :workspaceId AND i.id = :id")
    Optional<InvoiceEntity> findForUpdateByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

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
