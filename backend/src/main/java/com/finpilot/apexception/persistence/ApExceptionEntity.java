package com.finpilot.apexception.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A blocking issue on an invoice (business-workflows §3.5). Opened by the matching run that first finds it, kept up
 * to date by every run that still finds it, and resolved only by a run that no longer does (WF-41: no manual
 * resolve, no waivers). Its latest explanation is a copy of the newest finding; the runs keep the full history.
 */
@Entity
@Table(name = "ap_exceptions")
public class ApExceptionEntity {

    public static final String OPEN = "OPEN";
    public static final String RESOLVED = "RESOLVED";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "code", nullable = false, updatable = false, length = 40)
    private String code;

    @Column(name = "severity", nullable = false, updatable = false, length = 10)
    private String severity;

    @Column(name = "invoice_line_number", updatable = false)
    private Integer invoiceLineNumber;

    @Column(name = "purchase_order_line_number")
    private Integer purchaseOrderLineNumber;

    @Column(name = "expected_value", length = 100)
    private String expectedValue;

    @Column(name = "actual_value", length = 100)
    private String actualValue;

    @Column(name = "message", nullable = false, length = 300)
    private String message;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "assigned_to_actor_id")
    private UUID assignedToActorId;

    @Column(name = "opened_by_run_id", nullable = false, updatable = false)
    private UUID openedByRunId;

    @Column(name = "last_seen_run_id", nullable = false)
    private UUID lastSeenRunId;

    @Column(name = "resolved_by_run_id")
    private UUID resolvedByRunId;

    @Column(name = "previous_exception_id", updatable = false)
    private UUID previousExceptionId;

    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolution_type", length = 30)
    private String resolutionType;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ApExceptionEntity() {
    }

    public static ApExceptionEntity open(UUID workspaceId, UUID invoiceId, Finding finding, UUID runId,
            UUID previousExceptionId, Instant now) {
        ApExceptionEntity e = new ApExceptionEntity();
        e.id = UUID.randomUUID();
        e.workspaceId = Objects.requireNonNull(workspaceId);
        e.invoiceId = Objects.requireNonNull(invoiceId);
        e.code = finding.code();
        e.severity = finding.severity();
        e.invoiceLineNumber = finding.invoiceLineNumber();
        e.status = OPEN;
        e.openedByRunId = runId;
        e.previousExceptionId = previousExceptionId;
        e.openedAt = now;
        e.refresh(finding, runId);
        return e;
    }

    /** A later run still finds the issue: keep it open and take over the newest explanation. */
    public void seenAgain(Finding finding, UUID runId) {
        requireOpen();
        refresh(finding, runId);
    }

    /** A later run no longer finds the issue: the data was corrected (the only resolution in the MVP). */
    public void resolve(UUID runId, Instant now) {
        requireOpen();
        status = RESOLVED;
        resolvedByRunId = runId;
        resolvedAt = now;
        resolutionType = "DATA_CORRECTED";
    }

    private void refresh(Finding finding, UUID runId) {
        purchaseOrderLineNumber = finding.purchaseOrderLineNumber();
        expectedValue = finding.expectedValue();
        actualValue = finding.actualValue();
        message = finding.message();
        lastSeenRunId = runId;
    }

    private void requireOpen() {
        if (!OPEN.equals(status)) {
            throw new IllegalStateException("The exception is already resolved");
        }
    }

    /** The identity of an issue on one invoice: the same code on the same line (null = header). */
    public boolean sameIssue(String otherCode, Integer otherLine) {
        return code.equals(otherCode) && Objects.equals(invoiceLineNumber, otherLine);
    }

    public UUID getId() {
        return id;
    }

    public UUID getInvoiceId() {
        return invoiceId;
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

    public String getMessage() {
        return message;
    }

    public String getStatus() {
        return status;
    }

    public UUID getOpenedByRunId() {
        return openedByRunId;
    }

    public UUID getLastSeenRunId() {
        return lastSeenRunId;
    }

    public UUID getResolvedByRunId() {
        return resolvedByRunId;
    }

    public UUID getPreviousExceptionId() {
        return previousExceptionId;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public String getResolutionType() {
        return resolutionType;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    /** What a run found, as the exception module needs it (no dependency on the matching module). */
    public record Finding(String code, String severity, Integer invoiceLineNumber, Integer purchaseOrderLineNumber,
            String expectedValue, String actualValue, String message) {
    }
}
