package com.finpilot.supplier.domain;

/** Supplier lifecycle (business-workflows §3.1). Must match {@code ck_suppliers_status} (Flyway V4). */
public enum SupplierStatus {
    ACTIVE,
    INACTIVE
}
