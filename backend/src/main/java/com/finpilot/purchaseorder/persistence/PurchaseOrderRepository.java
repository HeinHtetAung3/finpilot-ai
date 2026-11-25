package com.finpilot.purchaseorder.persistence;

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

import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;

import jakarta.persistence.LockModeType;

/**
 * Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}).
 */
public interface PurchaseOrderRepository extends Repository<PurchaseOrderEntity, UUID> {

    PurchaseOrderEntity save(PurchaseOrderEntity order);

    PurchaseOrderEntity saveAndFlush(PurchaseOrderEntity order);

    Optional<PurchaseOrderEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    boolean existsByWorkspaceIdAndPoNumberIgnoreCase(UUID workspaceId, String poNumber);

    /**
     * Same lookup with {@code SELECT … FOR UPDATE}: serialises everything that consumes this order's quantities
     * (receipts now, invoice submission later). Lock order: purchase order first (database-constraints §5).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PurchaseOrderEntity p WHERE p.workspaceId = :workspaceId AND p.id = :id")
    Optional<PurchaseOrderEntity> findForUpdateByWorkspaceIdAndId(@Param("workspaceId") UUID workspaceId,
            @Param("id") UUID id);

    /** Discards a draft; its lines go with it (cascade). Returns the number of orders deleted. */
    long deleteByWorkspaceIdAndId(UUID workspaceId, UUID id);

    List<PurchaseOrderEntity> findByWorkspaceIdAndIdIn(UUID workspaceId, Collection<UUID> ids);

    /** PO lines by id, scoped to the workspace (lines of other workspaces are silently absent). */
    @Query("SELECT i FROM PurchaseOrderItemEntity i WHERE i.workspaceId = :workspaceId AND i.id IN :ids")
    List<PurchaseOrderItemEntity> findItemsByWorkspaceIdAndIdIn(@Param("workspaceId") UUID workspaceId,
            @Param("ids") Collection<UUID> ids);

    /** {@code pattern}: lower-case LIKE on the PO number with {@code !} as escape character ({@code "%"} = any). */
    @Query("""
            SELECT p FROM PurchaseOrderEntity p
             WHERE p.workspaceId = :workspaceId
               AND p.status IN :statuses
               AND LOWER(p.poNumber) LIKE :pattern ESCAPE '!'
            """)
    Page<PurchaseOrderEntity> findByWorkspaceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("statuses") Collection<PurchaseOrderStatus> statuses, @Param("pattern") String pattern,
            Pageable pageable);

    @Query("""
            SELECT p FROM PurchaseOrderEntity p
             WHERE p.workspaceId = :workspaceId
               AND p.supplierId = :supplierId
               AND p.status IN :statuses
               AND LOWER(p.poNumber) LIKE :pattern ESCAPE '!'
            """)
    Page<PurchaseOrderEntity> findByWorkspaceIdAndSupplierIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("supplierId") UUID supplierId, @Param("statuses") Collection<PurchaseOrderStatus> statuses,
            @Param("pattern") String pattern, Pageable pageable);

    /** Derived totals for a page of orders in one query (no N+1 over lines). */
    @Query("""
            SELECT i.purchaseOrder.id AS purchaseOrderId, SUM(i.lineAmount) AS total, COUNT(i) AS lineCount
              FROM PurchaseOrderItemEntity i
             WHERE i.workspaceId = :workspaceId AND i.purchaseOrder.id IN :ids
             GROUP BY i.purchaseOrder.id
            """)
    List<OrderTotals> sumLinesByWorkspaceIdAndOrderIds(@Param("workspaceId") UUID workspaceId,
            @Param("ids") Collection<UUID> ids);

    interface OrderTotals {
        UUID getPurchaseOrderId();

        BigDecimal getTotal();

        long getLineCount();
    }
}
