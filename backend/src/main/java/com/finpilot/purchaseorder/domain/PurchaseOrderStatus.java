package com.finpilot.purchaseorder.domain;

/**
 * Purchase order lifecycle (business-workflows §3.2). Must match {@code ck_purchase_orders_status} (Flyway V5).
 * {@code PARTIALLY_RECEIVED} and {@code RECEIVED} are reached through goods receipts (next slice), as is
 * {@code CLOSED}: a short close of a partly received order, with a reason (decision D-D2).
 */
public enum PurchaseOrderStatus {
    DRAFT,
    ISSUED,
    PARTIALLY_RECEIVED,
    RECEIVED,
    CLOSED,
    CANCELLED
}
