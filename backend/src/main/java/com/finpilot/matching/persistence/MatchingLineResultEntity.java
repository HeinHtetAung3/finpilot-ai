package com.finpilot.matching.persistence;

import java.math.BigDecimal;
import java.util.UUID;

import org.hibernate.annotations.Immutable;

import com.finpilot.matching.domain.MatchingResult;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * The values compared for one invoice line in one run (snapshot). The line number and values stay even if the draft
 * line is later removed; only the live {@code invoice_item_id} link is then cleared by the database.
 */
@Entity
@Immutable
@Table(name = "matching_line_results")
public class MatchingLineResultEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "matching_run_id", nullable = false, updatable = false)
    private MatchingRunEntity run;

    @Column(name = "invoice_line_number", nullable = false, updatable = false)
    private int invoiceLineNumber;

    @Column(name = "invoice_item_id", updatable = false)
    private UUID invoiceItemId;

    @Column(name = "purchase_order_item_id", updatable = false)
    private UUID purchaseOrderItemId;

    @Column(name = "purchase_order_line_number", updatable = false)
    private Integer purchaseOrderLineNumber;

    @Column(name = "invoiced_quantity", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal invoicedQuantity;

    @Column(name = "invoice_unit_price", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal invoiceUnitPrice;

    @Column(name = "ordered_quantity", updatable = false, precision = 12, scale = 3)
    private BigDecimal orderedQuantity;

    @Column(name = "po_unit_price", updatable = false, precision = 19, scale = 4)
    private BigDecimal poUnitPrice;

    @Column(name = "received_quantity", updatable = false, precision = 12, scale = 3)
    private BigDecimal receivedQuantity;

    @Column(name = "previously_billed_quantity", updatable = false, precision = 12, scale = 3)
    private BigDecimal previouslyBilledQuantity;

    @Column(name = "available_quantity", updatable = false, precision = 12, scale = 3)
    private BigDecimal availableQuantity;

    @Column(name = "outcome", nullable = false, updatable = false, length = 20)
    private String outcome;

    protected MatchingLineResultEntity() {
    }

    MatchingLineResultEntity(MatchingRunEntity run, MatchingResult.LineResult line) {
        this.id = UUID.randomUUID();
        this.workspaceId = run.getWorkspaceId();
        this.run = run;
        this.invoiceLineNumber = line.invoiceLineNumber();
        this.invoiceItemId = line.invoiceItemId();
        this.purchaseOrderItemId = line.purchaseOrderItemId();
        this.purchaseOrderLineNumber = line.purchaseOrderLineNumber();
        this.invoicedQuantity = line.invoicedQuantity();
        this.invoiceUnitPrice = line.invoiceUnitPrice();
        this.orderedQuantity = line.orderedQuantity();
        this.poUnitPrice = line.poUnitPrice();
        this.receivedQuantity = line.receivedQuantity();
        this.previouslyBilledQuantity = line.previouslyBilledQuantity();
        this.availableQuantity = line.availableQuantity();
        this.outcome = line.matched() ? "MATCHED" : "DISCREPANCY";
    }

    public int getInvoiceLineNumber() {
        return invoiceLineNumber;
    }

    public Integer getPurchaseOrderLineNumber() {
        return purchaseOrderLineNumber;
    }

    public BigDecimal getInvoicedQuantity() {
        return invoicedQuantity;
    }

    public BigDecimal getInvoiceUnitPrice() {
        return invoiceUnitPrice;
    }

    public BigDecimal getOrderedQuantity() {
        return orderedQuantity;
    }

    public BigDecimal getPoUnitPrice() {
        return poUnitPrice;
    }

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getPreviouslyBilledQuantity() {
        return previouslyBilledQuantity;
    }

    public BigDecimal getAvailableQuantity() {
        return availableQuantity;
    }

    public String getOutcome() {
        return outcome;
    }
}
