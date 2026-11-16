package com.finpilot.supplier.application;

import java.time.Instant;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.supplier.domain.SupplierStatus;
import com.finpilot.supplier.persistence.SupplierEntity;

/** Read model returned by {@link SupplierService}; the entity itself never leaves the service layer. */
public record SupplierView(UUID id, String supplierCode, String name, String contactName, String contactEmail,
        CurrencyCode defaultCurrency, int paymentTermsDays, SupplierStatus status, long version, Instant createdAt,
        Instant updatedAt, Instant deactivatedAt) {

    static SupplierView of(SupplierEntity s) {
        return new SupplierView(s.getId(), s.getSupplierCode(), s.getName(), s.getContactName(), s.getContactEmail(),
                s.getDefaultCurrency(), s.getPaymentTermsDays(), s.getStatus(), s.getVersion(), s.getCreatedAt(),
                s.getUpdatedAt(), s.getDeactivatedAt());
    }
}
