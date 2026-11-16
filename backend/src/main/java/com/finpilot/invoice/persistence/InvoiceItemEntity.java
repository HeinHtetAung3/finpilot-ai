package com.finpilot.invoice.persistence;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.Money;
import com.finpilot.invoice.domain.InvoiceDraft;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One billed line of an invoice. The amount is computed here and verified by a database CHECK. */
@Entity
@Table(name = "invoice_items")
public class InvoiceItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false, updatable = false)
    private InvoiceEntity invoice;

    @Column(name = "line_number", nullable = false)
    private int lineNumber;

    @Column(name = "purchase_order_item_id")
    private UUID purchaseOrderItemId;

    @Column(name = "description", nullable = false, length = 300)
    private String description;

    @Column(name = "quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    @Column(name = "line_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal lineAmount;

    protected InvoiceItemEntity() {
    }

    static InvoiceItemEntity create(InvoiceEntity invoice, int lineNumber, InvoiceDraft.Line line) {
        InvoiceItemEntity item = new InvoiceItemEntity();
        item.id = UUID.randomUUID();
        item.workspaceId = invoice.getWorkspaceId();
        item.invoice = invoice;
        item.lineNumber = lineNumber;
        item.apply(line);
        return item;
    }

    /** Overwrites the line's content (drafts only; the invoice enforces that). */
    void apply(InvoiceDraft.Line line) {
        purchaseOrderItemId = line.purchaseOrderItemId();
        description = line.description();
        quantity = line.quantity().setScale(Money.QUANTITY_SCALE, Money.ROUNDING);
        unitPrice = line.unitPrice().setScale(Money.UNIT_PRICE_SCALE, Money.ROUNDING);
        lineAmount = Money.lineAmount(quantity, unitPrice);
    }

    boolean sameContentAs(InvoiceDraft.Line line) {
        return Objects.equals(purchaseOrderItemId, line.purchaseOrderItemId())
                && description.equals(line.description())
                && quantity.compareTo(line.quantity()) == 0
                && unitPrice.compareTo(line.unitPrice()) == 0;
    }

    public UUID getId() {
        return id;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public UUID getPurchaseOrderItemId() {
        return purchaseOrderItemId;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getLineAmount() {
        return lineAmount;
    }
}
