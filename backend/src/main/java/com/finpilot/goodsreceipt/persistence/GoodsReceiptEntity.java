package com.finpilot.goodsreceipt.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A posted goods receipt (business-workflows §3.3). Immutable once written (WF-23): Hibernate never updates it and
 * a database trigger rejects updates. Receipt lines carry the receipt's purchase order id so the database can prove
 * that every line belongs to that order (same-parent composite FKs, Flyway V7).
 */
@Entity
@Immutable
@Table(name = "goods_receipts")
public class GoodsReceiptEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "receipt_number", nullable = false, updatable = false, length = 20)
    private String receiptNumber;

    @Column(name = "received_date", nullable = false, updatable = false)
    private LocalDate receivedDate;

    @Column(name = "notes", updatable = false, length = 1000)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by_actor_id", updatable = false)
    private UUID createdByActorId;

    @OneToMany(mappedBy = "goodsReceipt", cascade = CascadeType.PERSIST)
    private List<GoodsReceiptItemEntity> items = new ArrayList<>();

    /**
     * Ids are assigned in Java and there is no {@code @Version}, so Spring Data cannot tell a new receipt from a
     * stored one; without this flag {@code save} would {@code merge} (and look up the new lines) instead of persist.
     */
    @Transient
    private boolean isNew = true;

    protected GoodsReceiptEntity() {
    }

    /** @param actorId {@code null} for SYSTEM (seed data) */
    public static GoodsReceiptEntity post(UUID workspaceId, UUID purchaseOrderId, String receiptNumber,
            LocalDate receivedDate, String notes, UUID actorId, Instant now) {
        GoodsReceiptEntity receipt = new GoodsReceiptEntity();
        receipt.id = UUID.randomUUID();
        receipt.workspaceId = Objects.requireNonNull(workspaceId);
        receipt.purchaseOrderId = Objects.requireNonNull(purchaseOrderId);
        receipt.receiptNumber = Objects.requireNonNull(receiptNumber);
        receipt.receivedDate = Objects.requireNonNull(receivedDate);
        receipt.notes = notes == null || notes.isBlank() ? null : notes.strip();
        receipt.createdAt = now;
        receipt.createdByActorId = actorId;
        return receipt;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markStored() {
        isNew = false;
    }

    public void addLine(UUID purchaseOrderItemId, BigDecimal quantityReceived) {
        items.add(new GoodsReceiptItemEntity(this, purchaseOrderItemId, quantityReceived));
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public LocalDate getReceivedDate() {
        return receivedDate;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedByActorId() {
        return createdByActorId;
    }

    public List<GoodsReceiptItemEntity> getItems() {
        return List.copyOf(items);
    }
}
