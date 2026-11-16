package com.finpilot.supplier.seed;

import java.util.Map;

import com.finpilot.supplier.persistence.SupplierEntity;

/** Output of {@link SupplierSeeder}, by supplier code, for later seeders (purchase orders, invoices). */
public record SeededSuppliers(Map<String, SupplierEntity> byCode) {

    public SeededSuppliers {
        byCode = Map.copyOf(byCode);
    }

    public SupplierEntity get(String code) {
        SupplierEntity supplier = byCode.get(code);
        if (supplier == null) {
            throw new IllegalStateException("Supplier " + code + " was not seeded");
        }
        return supplier;
    }
}
