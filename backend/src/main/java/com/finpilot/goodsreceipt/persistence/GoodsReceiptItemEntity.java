package com.finpilot.goodsreceipt.persistence;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One received PO line within a receipt (immutable, WF-23). */
@Entity
@Immutable
@Table(name = "goods_receipt_items")
public class GoodsReceiptItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "goods_receipt_id", nullable = false, updatable = false)
    private GoodsReceiptEntity goodsReceipt;

    /** Copy of the receipt's order: part of both same-parent composite FKs. */
    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "purchase_order_item_id", nullable = false, updatable = false)
    private UUID purchaseOrderItemId;

    @Column(name = "quantity_received", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal quantityReceived;

    protected GoodsReceiptItemEntity() {
    }

    GoodsReceiptItemEntity(GoodsReceiptEntity receipt, UUID purchaseOrderItemId, BigDecimal quantityReceived) {
        this.id = UUID.randomUUID();
        this.workspaceId = receipt.getWorkspaceId();
        this.goodsReceipt = receipt;
        this.purchaseOrderId = receipt.getPurchaseOrderId();
        this.purchaseOrderItemId = Objects.requireNonNull(purchaseOrderItemId);
        this.quantityReceived = Objects.requireNonNull(quantityReceived);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPurchaseOrderItemId() {
        return purchaseOrderItemId;
    }

    public BigDecimal getQuantityReceived() {
        return quantityReceived;
    }
}
