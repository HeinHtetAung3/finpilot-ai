package com.finpilot.purchaseorder.persistence;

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
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;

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
 * Purchase order aggregate (header + lines). Lifecycle rules live in its methods (business-workflows §3.2):
 * drafts can be replaced and discarded; issuing freezes everything (WF-11); only an issued order without receipts
 * can be cancelled, with a reason (WF-12). Totals are derived from the lines, never stored.
 */
@Entity
@Table(name = "purchase_orders")
public class PurchaseOrderEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "po_number", nullable = false, updatable = false, length = 20)
    private String poNumber;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "order_date", nullable = false)
    private LocalDate orderDate;

    @Column(name = "expected_delivery_date")
    private LocalDate expectedDeliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PurchaseOrderStatus status;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "issued_at")
    private Instant issuedAt;

    @Column(name = "issued_by_actor_id")
    private UUID issuedByActorId;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "close_reason", length = 500)
    private String closeReason;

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

    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNumber ASC")
    private List<PurchaseOrderItemEntity> items = new ArrayList<>();

    protected PurchaseOrderEntity() {
    }

    /** @param actorId {@code null} for SYSTEM (seed data) */
    public static PurchaseOrderEntity createDraft(UUID workspaceId, String poNumber, PurchaseOrderDraft draft,
            UUID actorId, Instant now) {
        PurchaseOrderEntity order = new PurchaseOrderEntity();
        order.id = UUID.randomUUID();
        order.workspaceId = Objects.requireNonNull(workspaceId);
        order.poNumber = Objects.requireNonNull(poNumber);
        order.status = PurchaseOrderStatus.DRAFT;
        order.createdAt = now;
        order.createdByActorId = actorId;
        order.applyHeader(draft);
        order.replaceLines(draft.lines());
        order.touch(actorId, now);
        return order;
    }

    /**
     * Replaces header and lines of a draft. Returns what changed (allow-listed summary for audit), empty if nothing
     * changed. Existing line rows are reused by position so their ids stay stable; surplus lines are removed and new
     * ones appended — this also avoids a unique-key clash on (purchase_order_id, line_number) during flush.
     */
    public Map<String, String[]> replaceDraft(PurchaseOrderDraft draft, UUID actorId, Instant now) {
        requireStatus(PurchaseOrderStatus.DRAFT, "Only a draft purchase order can be edited");
        Map<String, String[]> changes = new LinkedHashMap<>();
        diff(changes, "supplierId", supplierId, draft.supplierId());
        diff(changes, "currency", currency, draft.currency());
        diff(changes, "orderDate", orderDate, draft.orderDate());
        diff(changes, "expectedDeliveryDate", expectedDeliveryDate, draft.expectedDeliveryDate());
        diff(changes, "notes", notes, draft.notes());
        boolean linesChanged = items.size() != draft.lines().size();
        for (int i = 0; !linesChanged && i < items.size(); i++) {
            linesChanged = !items.get(i).sameContentAs(draft.lines().get(i));
        }
        if (changes.isEmpty() && !linesChanged) {
            return changes;
        }
        String totalBefore = Money.formatAmount(total());
        int linesBefore = items.size();
        applyHeader(draft);
        replaceLines(draft.lines());
        if (linesChanged) {
            changes.put("lines", new String[] {String.valueOf(linesBefore), String.valueOf(items.size())});
            diff(changes, "totalAmount", totalBefore, Money.formatAmount(total()));
        }
        touch(actorId, now);
        return changes;
    }

    /** DRAFT → ISSUED: header and lines are frozen from now on (WF-11). */
    public void issue(UUID actorId, Instant now) {
        requireStatus(PurchaseOrderStatus.DRAFT, "Only a draft purchase order can be issued");
        status = PurchaseOrderStatus.ISSUED;
        issuedAt = now;
        issuedByActorId = actorId;
        touch(actorId, now);
    }

    /** ISSUED (no receipts yet) → CANCELLED, with a reason (WF-12). */
    public void cancel(String reason, UUID actorId, Instant now) {
        requireStatus(PurchaseOrderStatus.ISSUED, "Only an issued purchase order without receipts can be cancelled");
        status = PurchaseOrderStatus.CANCELLED;
        cancelledAt = now;
        cancelReason = Objects.requireNonNull(reason).strip();
        touch(actorId, now);
    }

    /**
     * A goods receipt was posted (WF-14): the status follows the cumulative received quantities. Returns the
     * previous status when it changed, or {@code null}. Only issued or partially received orders accept receipts
     * (WF-20); the caller holds the PO row lock.
     */
    public PurchaseOrderStatus recordReceipt(boolean everyLineFullyReceived, UUID actorId, Instant now) {
        if (status != PurchaseOrderStatus.ISSUED && status != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new IllegalStateException("Only an issued or partially received purchase order accepts receipts");
        }
        PurchaseOrderStatus next = everyLineFullyReceived ? PurchaseOrderStatus.RECEIVED
                : PurchaseOrderStatus.PARTIALLY_RECEIVED;
        if (next == status) {
            return null;
        }
        PurchaseOrderStatus previous = status;
        status = next;
        touch(actorId, now);
        return previous;
    }

    /** PARTIALLY_RECEIVED → CLOSED: the rest will not be delivered (short close, decision D-D2). */
    public void close(String reason, UUID actorId, Instant now) {
        requireStatus(PurchaseOrderStatus.PARTIALLY_RECEIVED,
                "Only a partially received purchase order can be closed");
        status = PurchaseOrderStatus.CLOSED;
        closedAt = now;
        closeReason = Objects.requireNonNull(reason).strip();
        touch(actorId, now);
    }

    public BigDecimal total() {
        return Money.sum(items.stream().map(PurchaseOrderItemEntity::getLineAmount).toList());
    }

    private void applyHeader(PurchaseOrderDraft draft) {
        supplierId = draft.supplierId();
        currency = draft.currency();
        orderDate = draft.orderDate();
        expectedDeliveryDate = draft.expectedDeliveryDate();
        notes = draft.notes();
    }

    private void replaceLines(List<PurchaseOrderDraft.Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (i < items.size()) {
                items.get(i).apply(lines.get(i));
            }
            else {
                items.add(PurchaseOrderItemEntity.create(this, i + 1, lines.get(i)));
            }
        }
        while (items.size() > lines.size()) {
            items.remove(items.size() - 1);
        }
    }

    private void requireStatus(PurchaseOrderStatus expected, String message) {
        if (status != expected) {
            throw new IllegalStateException(message);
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

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getPoNumber() {
        return poNumber;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public LocalDate getOrderDate() {
        return orderDate;
    }

    public LocalDate getExpectedDeliveryDate() {
        return expectedDeliveryDate;
    }

    public PurchaseOrderStatus getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getCloseReason() {
        return closeReason;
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

    public List<PurchaseOrderItemEntity> getItems() {
        return List.copyOf(items);
    }
}
