package com.finpilot.purchaseorder.seed;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderItemEntity;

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

    /** Id of a seeded order, for later seeders that must not depend on the PO entity. */
    public UUID id(String poNumber) {
        return get(poNumber).getId();
    }

    /** Line ids of a seeded order in line-number order. */
    public List<UUID> lineIds(String poNumber) {
        return get(poNumber).getItems().stream().map(PurchaseOrderItemEntity::getId).toList();
    }
}
