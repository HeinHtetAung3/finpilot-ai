package com.finpilot.supplier.persistence;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.supplier.domain.SupplierDetails;
import com.finpilot.supplier.domain.SupplierStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Persistence type for {@code suppliers}; never returned by the API. Behaviour lives in intention-revealing methods
 * (create / update / deactivate / reactivate) so lifecycle rules cannot be bypassed with setters.
 */
@Entity
@Table(name = "suppliers")
public class SupplierEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "supplier_code", nullable = false, updatable = false, length = 20)
    private String supplierCode;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "contact_name", length = 120)
    private String contactName;

    @Column(name = "contact_email", length = 254)
    private String contactEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_currency", nullable = false, length = 3)
    private CurrencyCode defaultCurrency;

    @Column(name = "payment_terms_days", nullable = false)
    private Integer paymentTermsDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SupplierStatus status;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    /** Optimistic lock: Hibernate increments it on every update and rejects stale concurrent writes. */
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

    protected SupplierEntity() {
    }

    /** @param actorId {@code null} for SYSTEM (seed data) */
    public static SupplierEntity create(UUID workspaceId, String supplierCode, SupplierDetails details, UUID actorId,
            Instant now) {
        SupplierEntity supplier = new SupplierEntity();
        supplier.id = UUID.randomUUID();
        supplier.workspaceId = Objects.requireNonNull(workspaceId);
        supplier.supplierCode = Objects.requireNonNull(supplierCode);
        supplier.status = SupplierStatus.ACTIVE;
        supplier.createdAt = now;
        supplier.createdByActorId = actorId;
        supplier.apply(details);
        supplier.touch(actorId, now);
        return supplier;
    }

    /**
     * Applies new details and returns what changed, field → {from, to} (empty if nothing changed). Only these
     * allow-listed business fields are ever reported, so audit entries cannot pick up internal columns.
     */
    public Map<String, String[]> update(SupplierDetails details, UUID actorId, Instant now) {
        Map<String, String[]> changes = new LinkedHashMap<>();
        diff(changes, "name", name, details.name());
        diff(changes, "contactName", contactName, details.contactName());
        diff(changes, "contactEmail", contactEmail, details.contactEmail());
        diff(changes, "defaultCurrency", defaultCurrency, details.defaultCurrency());
        diff(changes, "paymentTermsDays", paymentTermsDays, details.paymentTermsDays());
        if (!changes.isEmpty()) {
            apply(details);
            touch(actorId, now);
        }
        return changes;
    }

    public void deactivate(UUID actorId, Instant now) {
        if (status != SupplierStatus.ACTIVE) {
            throw new IllegalStateException("Only an ACTIVE supplier can be deactivated");
        }
        status = SupplierStatus.INACTIVE;
        deactivatedAt = now;
        touch(actorId, now);
    }

    public void reactivate(UUID actorId, Instant now) {
        if (status != SupplierStatus.INACTIVE) {
            throw new IllegalStateException("Only an INACTIVE supplier can be reactivated");
        }
        status = SupplierStatus.ACTIVE;
        deactivatedAt = null;
        touch(actorId, now);
    }

    private void apply(SupplierDetails details) {
        name = details.name();
        contactName = details.contactName();
        contactEmail = details.contactEmail();
        defaultCurrency = details.defaultCurrency();
        paymentTermsDays = details.paymentTermsDays();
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

    public String getSupplierCode() {
        return supplierCode;
    }

    public String getName() {
        return name;
    }

    public String getContactName() {
        return contactName;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public CurrencyCode getDefaultCurrency() {
        return defaultCurrency;
    }

    public int getPaymentTermsDays() {
        return paymentTermsDays;
    }

    public SupplierStatus getStatus() {
        return status;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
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
}
