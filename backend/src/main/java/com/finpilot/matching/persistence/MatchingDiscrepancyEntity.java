package com.finpilot.matching.persistence;

import java.math.BigDecimal;
import java.util.UUID;

import org.hibernate.annotations.Immutable;

import com.finpilot.matching.domain.MatchingResult;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One finding of a run (immutable). Header-level findings have no line result. */
@Entity
@Immutable
@Table(name = "matching_discrepancies")
public class MatchingDiscrepancyEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "matching_run_id", nullable = false, updatable = false)
    private MatchingRunEntity run;

    /** Cascade, so the line result is always inserted first: rows are immutable, an FK cannot be filled in later. */
    @ManyToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST)
    @JoinColumn(name = "matching_line_result_id", updatable = false)
    private MatchingLineResultEntity lineResult;

    @Column(name = "finding_number", nullable = false, updatable = false)
    private int findingNumber;

    @Column(name = "code", nullable = false, updatable = false, length = 40)
    private String code;

    @Column(name = "severity", nullable = false, updatable = false, length = 10)
    private String severity;

    @Column(name = "invoice_line_number", updatable = false)
    private Integer invoiceLineNumber;

    @Column(name = "purchase_order_line_number", updatable = false)
    private Integer purchaseOrderLineNumber;

    @Column(name = "expected_value", updatable = false, length = 100)
    private String expectedValue;

    @Column(name = "actual_value", updatable = false, length = 100)
    private String actualValue;

    @Column(name = "tolerance_percent", updatable = false, precision = 5, scale = 2)
    private BigDecimal tolerancePercent;

    @Column(name = "message", nullable = false, updatable = false, length = 300)
    private String message;

    protected MatchingDiscrepancyEntity() {
    }

    MatchingDiscrepancyEntity(MatchingRunEntity run, MatchingLineResultEntity lineResult,
            MatchingResult.Discrepancy d, int position) {
        this.id = UUID.randomUUID();
        this.workspaceId = run.getWorkspaceId();
        this.run = run;
        this.lineResult = lineResult;
        this.findingNumber = position + 1;
        this.code = d.code().name();
        this.severity = d.severity().name();
        this.invoiceLineNumber = d.invoiceLineNumber();
        this.purchaseOrderLineNumber = d.purchaseOrderLineNumber();
        this.expectedValue = d.expectedValue();
        this.actualValue = d.actualValue();
        this.tolerancePercent = d.tolerancePercent();
        this.message = d.message();
    }

    int position() {
        return findingNumber;
    }

    public String getCode() {
        return code;
    }

    public String getSeverity() {
        return severity;
    }

    public Integer getInvoiceLineNumber() {
        return invoiceLineNumber;
    }

    public Integer getPurchaseOrderLineNumber() {
        return purchaseOrderLineNumber;
    }

    public String getExpectedValue() {
        return expectedValue;
    }

    public String getActualValue() {
        return actualValue;
    }

    public BigDecimal getTolerancePercent() {
        return tolerancePercent;
    }

    public String getMessage() {
        return message;
    }
}
