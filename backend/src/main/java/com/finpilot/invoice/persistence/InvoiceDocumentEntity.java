package com.finpilot.invoice.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * Metadata of one uploaded invoice document (Flyway V8). The bytes live in {@code DocumentStorage} under the random
 * {@link #getStorageKey() storage key}; nothing here is derived from the user's filename except the sanitised
 * display name. Rows are inserted or deleted, never updated.
 */
@Entity
@Immutable
@Table(name = "invoice_documents")
public class InvoiceDocumentEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "storage_key", nullable = false, updatable = false, length = 200)
    private String storageKey;

    @Column(name = "original_filename", nullable = false, updatable = false, length = 255)
    private String originalFilename;

    @Column(name = "media_type", nullable = false, updatable = false, length = 50)
    private String mediaType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "sha256", nullable = false, updatable = false)
    private byte[] sha256;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    @Column(name = "uploaded_by_actor_id", updatable = false)
    private UUID uploadedByActorId;

    /** Ids are assigned in Java and there is no version, so tell Spring Data this row is new (persist, not merge). */
    @Transient
    private boolean isNew = true;

    protected InvoiceDocumentEntity() {
    }

    public static InvoiceDocumentEntity create(UUID workspaceId, UUID invoiceId, String storageKey, String filename,
            String mediaType, long sizeBytes, byte[] sha256, UUID actorId, Instant now) {
        InvoiceDocumentEntity d = new InvoiceDocumentEntity();
        d.id = UUID.randomUUID();
        d.workspaceId = Objects.requireNonNull(workspaceId);
        d.invoiceId = Objects.requireNonNull(invoiceId);
        d.storageKey = Objects.requireNonNull(storageKey);
        d.originalFilename = Objects.requireNonNull(filename);
        d.mediaType = Objects.requireNonNull(mediaType);
        d.sizeBytes = sizeBytes;
        d.sha256 = sha256.clone();
        d.uploadedAt = now;
        d.uploadedByActorId = actorId;
        return d;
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

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getMediaType() {
        return mediaType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public byte[] getSha256() {
        return sha256.clone();
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }
}
