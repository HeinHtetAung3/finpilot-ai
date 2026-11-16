package com.finpilot.purchaseorder.seed;

import java.util.Map;

import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;

/** Output of {@link PurchaseOrderSeeder}, by PO number, for later seeders (receipts, invoices). */
public record SeededPurchaseOrders(Map<String, PurchaseOrderEntity> byNumber) {

    public SeededPurchaseOrders {
        byNumber = Map.copyOf(byNumber);
    }

    public PurchaseOrderEntity get(String poNumber) {
        PurchaseOrderEntity order = byNumber.get(poNumber);
        if (order == null) {
            throw new IllegalStateException("Purchase order " + poNumber + " was not seeded");
        }
        return order;
    }
}
