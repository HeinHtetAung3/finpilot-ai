package com.finpilot.goodsreceipt.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface GoodsReceiptRepository extends Repository<GoodsReceiptEntity, UUID> {

    GoodsReceiptEntity saveAndFlush(GoodsReceiptEntity receipt);

    Optional<GoodsReceiptEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    List<GoodsReceiptEntity> findByWorkspaceIdAndPurchaseOrderIdOrderByReceiptNumberAsc(UUID workspaceId,
            UUID purchaseOrderId);

    Page<GoodsReceiptEntity> findByWorkspaceIdAndReceivedDateBetween(UUID workspaceId, LocalDate from, LocalDate to,
            Pageable pageable);

    Page<GoodsReceiptEntity> findByWorkspaceIdAndPurchaseOrderIdAndReceivedDateBetween(UUID workspaceId,
            UUID purchaseOrderId, LocalDate from, LocalDate to, Pageable pageable);

    /** Cumulative received quantity per PO line of one order (index-only scan on the INCLUDE index, Flyway V7). */
    @Query("""
            SELECT i.purchaseOrderItemId AS purchaseOrderItemId, SUM(i.quantityReceived) AS received
              FROM GoodsReceiptItemEntity i
             WHERE i.workspaceId = :workspaceId AND i.purchaseOrderId = :purchaseOrderId
             GROUP BY i.purchaseOrderItemId
            """)
    List<ReceivedQuantity> sumReceivedByWorkspaceIdAndPurchaseOrderId(@Param("workspaceId") UUID workspaceId,
            @Param("purchaseOrderId") UUID purchaseOrderId);

    /** Line counts for a page of receipts in one query (no N+1). */
    @Query("""
            SELECT i.goodsReceipt.id AS goodsReceiptId, COUNT(i) AS lineCount
              FROM GoodsReceiptItemEntity i
             WHERE i.workspaceId = :workspaceId AND i.goodsReceipt.id IN :ids
             GROUP BY i.goodsReceipt.id
            """)
    List<ReceiptLineCount> countLinesByWorkspaceIdAndReceiptIds(@Param("workspaceId") UUID workspaceId,
            @Param("ids") Collection<UUID> ids);

    interface ReceivedQuantity {
        UUID getPurchaseOrderItemId();

        BigDecimal getReceived();
    }

    interface ReceiptLineCount {
        UUID getGoodsReceiptId();

        long getLineCount();
    }
}
