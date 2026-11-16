package com.finpilot.purchaseorder.persistence;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.Money;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One line of a purchase order. Its amount is always computed here, never accepted from a client. */
@Entity
@Table(name = "purchase_order_items")
public class PurchaseOrderItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false, updatable = false)
    private PurchaseOrderEntity purchaseOrder;

    @Column(name = "line_number", nullable = false)
    private Integer lineNumber;

    @Column(name = "item_code", length = 40)
    private String itemCode;

    @Column(name = "description", nullable = false, length = 300)
    private String description;

    @Column(name = "quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(name = "unit_of_measure", nullable = false, length = 10)
    private String unitOfMeasure;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    @Column(name = "line_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal lineAmount;

    protected PurchaseOrderItemEntity() {
    }

    static PurchaseOrderItemEntity create(PurchaseOrderEntity order, int lineNumber, PurchaseOrderDraft.Line line) {
        PurchaseOrderItemEntity item = new PurchaseOrderItemEntity();
        item.id = UUID.randomUUID();
        item.workspaceId = order.getWorkspaceId();
        item.purchaseOrder = order;
        item.lineNumber = lineNumber;
        item.apply(line);
        return item;
    }

    /** Overwrites the line's content (drafts only; the order enforces that). */
    void apply(PurchaseOrderDraft.Line line) {
        itemCode = line.itemCode();
        description = line.description();
        quantity = line.quantity().setScale(Money.QUANTITY_SCALE, Money.ROUNDING);
        unitOfMeasure = line.unitOfMeasure();
        unitPrice = line.unitPrice().setScale(Money.UNIT_PRICE_SCALE, Money.ROUNDING);
        lineAmount = Money.lineAmount(quantity, unitPrice);
    }

    boolean sameContentAs(PurchaseOrderDraft.Line line) {
        return Objects.equals(itemCode, line.itemCode())
                && description.equals(line.description())
                && quantity.compareTo(line.quantity()) == 0
                && unitOfMeasure.equals(line.unitOfMeasure())
                && unitPrice.compareTo(line.unitPrice()) == 0;
    }

    public UUID getId() {
        return id;
    }

    /** The owning order's id (reading the id does not load the lazy order). */
    public UUID getPurchaseOrderId() {
        return purchaseOrder.getId();
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public String getItemCode() {
        return itemCode;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public String getUnitOfMeasure() {
        return unitOfMeasure;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getLineAmount() {
        return lineAmount;
    }
}
