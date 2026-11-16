package com.finpilot.supplier.api;

import java.time.Instant;
import java.util.UUID;

import com.finpilot.supplier.application.SupplierView;

/** Supplier as returned by the API (docs/api-design.md §3.3). */
public record SupplierResponse(UUID id, String supplierCode, String name, String contactName, String contactEmail,
        String defaultCurrency, int paymentTermsDays, String status, long version, Instant createdAt,
        Instant updatedAt, Instant deactivatedAt) {

    static SupplierResponse from(SupplierView v) {
        return new SupplierResponse(v.id(), v.supplierCode(), v.name(), v.contactName(), v.contactEmail(),
                v.defaultCurrency().name(), v.paymentTermsDays(), v.status().name(), v.version(), v.createdAt(),
                v.updatedAt(), v.deactivatedAt());
    }
}
