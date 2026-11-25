package com.finpilot.invoice.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.money.Money;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Invoice aggregate (header as printed by the supplier + billed lines), business-workflows §3.4. Only drafts can be
 * replaced or discarded (WF-30); changing a draft that was already matched marks the result {@code OUTDATED}
 * (WF-35). Header amounts are stored exactly as stated; matching compares them with the lines (rule M9).
 */
@Entity
@Table(name = "invoices")
public class InvoiceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "reference", nullable = false, updatable = false, length = 20)
    private String reference;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "purchase_order_id")
    private UUID purchaseOrderId;

    @Column(name = "supplier_invoice_number", nullable = false, length = 50)
    private String supplierInvoiceNumber;

    @Column(name = "supplier_invoice_number_normalized", nullable = false, length = 50)
    private String supplierInvoiceNumberNormalized;

    @Column(name = "invoice_date", nullable = false)
    private LocalDate invoiceDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "subtotal_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal subtotalAmount;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InvoiceStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status", nullable = false, length = 20)
    private MatchStatus matchStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private InvoiceSource source;

    @Column(name = "revision", nullable = false)
    private int revision;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "payment_ready_at")
    private Instant paymentReadyAt;

    @Column(name = "payment_ready_by_actor_id")
    private UUID paymentReadyByActorId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by_actor_id", updatable = false)
    private UUID createdByActorId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by_actor_id")
    private UUID updatedByActorId;

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNumber ASC")
    private List<InvoiceItemEntity> items = new ArrayList<>();

    protected InvoiceEntity() {
    }

    /** @param actorId {@code null} for SYSTEM (seed data) */
    public static InvoiceEntity createDraft(UUID workspaceId, String reference, InvoiceDraft draft,
            InvoiceSource source, UUID actorId, Instant now) {
        InvoiceEntity invoice = new InvoiceEntity();
        invoice.id = UUID.randomUUID();
        invoice.workspaceId = Objects.requireNonNull(workspaceId);
        invoice.reference = Objects.requireNonNull(reference);
        invoice.status = InvoiceStatus.DRAFT;
        invoice.matchStatus = MatchStatus.NOT_RUN;
        invoice.source = Objects.requireNonNull(source);
        invoice.revision = 1;
        invoice.createdAt = now;
        invoice.createdByActorId = actorId;
        invoice.applyHeader(draft);
        invoice.replaceLines(draft.lines());
        invoice.touch(actorId, now);
        return invoice;
    }

    /**
     * Replaces header and lines of a draft. Returns the allow-listed changes for audit (empty if nothing changed).
     * Line rows are reused by position so their ids stay stable.
     */
    public Map<String, String[]> replaceDraft(InvoiceDraft draft, UUID actorId, Instant now) {
        requireDraft("Only a draft invoice can be edited");
        Map<String, String[]> changes = new LinkedHashMap<>();
        diff(changes, "supplierId", supplierId, draft.supplierId());
        diff(changes, "purchaseOrderId", purchaseOrderId, draft.purchaseOrderId());
        diff(changes, "invoiceNumber", supplierInvoiceNumber, draft.invoiceNumber());
        diff(changes, "invoiceDate", invoiceDate, draft.invoiceDate());
        diff(changes, "dueDate", dueDate, draft.dueDate());
        diff(changes, "currency", currency, draft.currency());
        diffAmount(changes, "subtotalAmount", subtotalAmount, draft.subtotalAmount());
        diffAmount(changes, "taxAmount", taxAmount, draft.taxAmount());
        diffAmount(changes, "totalAmount", totalAmount, draft.totalAmount());
        diff(changes, "notes", notes, draft.notes());
        boolean linesChanged = items.size() != draft.lines().size();
        for (int i = 0; !linesChanged && i < items.size(); i++) {
            linesChanged = !items.get(i).sameContentAs(draft.lines().get(i));
        }
        if (changes.isEmpty() && !linesChanged) {
            return changes;
        }
        int linesBefore = items.size();
        String linesTotalBefore = Money.formatAmount(linesTotal());
        applyHeader(draft);
        replaceLines(draft.lines());
        if (linesChanged) {
            changes.put("lines", new String[] {String.valueOf(linesBefore), String.valueOf(items.size())});
            diff(changes, "linesTotal", linesTotalBefore, Money.formatAmount(linesTotal()));
        }
        if (matchStatus != MatchStatus.NOT_RUN && matchStatus != MatchStatus.OUTDATED) {
            changes.put("matchStatus", new String[] {matchStatus.name(), MatchStatus.OUTDATED.name()});
            matchStatus = MatchStatus.OUTDATED; // WF-35
        }
        touch(actorId, now);
        return changes;
    }

    /** Σ line amounts (server-computed). Compared with the stated subtotal by matching, never stored. */
    public BigDecimal linesTotal() {
        return Money.sum(items.stream().map(InvoiceItemEntity::getLineAmount).toList());
    }

    /** The result of a matching run on this draft (WF-62: only drafts change their match status). */
    public void recordMatchStatus(MatchStatus result, Instant now) {
        requireDraft("Only a draft invoice can be matched");
        if (result != MatchStatus.MATCHED && result != MatchStatus.EXCEPTION) {
            throw new IllegalArgumentException("A run ends MATCHED or EXCEPTION");
        }
        matchStatus = result;
        updatedAt = now;
    }

    /** WF-50: a draft whose matching run (in the same transaction) just returned MATCHED goes to approval. */
    public void submit(UUID actorId, Instant now) {
        requireDraft("Only a draft invoice can be submitted");
        if (matchStatus != MatchStatus.MATCHED) {
            throw new IllegalStateException("Only a matched draft can be submitted");
        }
        status = InvoiceStatus.PENDING_APPROVAL;
        touch(actorId, now);
    }

    /** WF-51/52: the approver's decision on the pending request (maker-checker is checked by the caller and the DB). */
    public void recordDecision(boolean approved, UUID actorId, Instant now) {
        requireStatus(InvoiceStatus.PENDING_APPROVAL, "Only an invoice pending approval can be decided");
        status = approved ? InvoiceStatus.APPROVED : InvoiceStatus.REJECTED;
        touch(actorId, now);
    }

    /**
     * WF-31: a rejected invoice becomes a draft again with the next revision. The last result described the previous
     * revision, so matching must run again before the next submission ({@code OUTDATED}).
     */
    public void revise(UUID actorId, Instant now) {
        requireStatus(InvoiceStatus.REJECTED, "Only a rejected invoice can be revised");
        status = InvoiceStatus.DRAFT;
        revision++;
        matchStatus = MatchStatus.OUTDATED;
        touch(actorId, now);
    }

    /** WF-33 / BR-15: a status only; no payment, file or supplier message is created. Final. */
    public void markPaymentReady(UUID actorId, Instant now) {
        requireStatus(InvoiceStatus.APPROVED, "Only an approved invoice can be marked payment-ready");
        status = InvoiceStatus.PAYMENT_READY;
        paymentReadyAt = now;
        paymentReadyByActorId = actorId;
        touch(actorId, now);
    }

    private void requireStatus(InvoiceStatus expected, String message) {
        if (status != expected) {
            throw new IllegalStateException(message);
        }
    }

    public void requireDraft(String message) {
        if (status != InvoiceStatus.DRAFT) {
            throw new IllegalStateException(message);
        }
    }

    private void applyHeader(InvoiceDraft draft) {
        supplierId = draft.supplierId();
        purchaseOrderId = draft.purchaseOrderId();
        supplierInvoiceNumber = draft.invoiceNumber();
        supplierInvoiceNumberNormalized = draft.normalizedNumber();
        invoiceDate = draft.invoiceDate();
        dueDate = draft.dueDate();
        currency = draft.currency();
        subtotalAmount = draft.subtotalAmount().setScale(Money.AMOUNT_SCALE, Money.ROUNDING);
        taxAmount = draft.taxAmount().setScale(Money.AMOUNT_SCALE, Money.ROUNDING);
        totalAmount = draft.totalAmount().setScale(Money.AMOUNT_SCALE, Money.ROUNDING);
        notes = draft.notes();
    }

    private void replaceLines(List<InvoiceDraft.Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (i < items.size()) {
                items.get(i).apply(lines.get(i));
            }
            else {
                items.add(InvoiceItemEntity.create(this, i + 1, lines.get(i)));
            }
        }
        while (items.size() > lines.size()) {
            items.remove(items.size() - 1);
        }
    }

    private void touch(UUID actorId, Instant now) {
        updatedAt = now;
        updatedByActorId = actorId;
    }

    private static void diff(Map<String, String[]> changes, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changes.put(field, new String[] {before == null ? null : before.toString(),
                    after == null ? null : after.toString()});
        }
    }

    private static void diffAmount(Map<String, String[]> changes, String field, BigDecimal before,
            BigDecimal after) {
        if (before == null || before.compareTo(after) != 0) {
            changes.put(field, new String[] {before == null ? null : Money.formatAmount(before),
                    Money.formatAmount(after)});
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getReference() {
        return reference;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public String getSupplierInvoiceNumber() {
        return supplierInvoiceNumber;
    }

    public String getSupplierInvoiceNumberNormalized() {
        return supplierInvoiceNumberNormalized;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public BigDecimal getSubtotalAmount() {
        return subtotalAmount;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public InvoiceStatus getStatus() {
        return status;
    }

    public MatchStatus getMatchStatus() {
        return matchStatus;
    }

    public InvoiceSource getSource() {
        return source;
    }

    public int getRevision() {
        return revision;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getPaymentReadyAt() {
        return paymentReadyAt;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<InvoiceItemEntity> getItems() {
        return List.copyOf(items);
    }
}
