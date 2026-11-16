package com.finpilot.invoice.domain;

/**
 * Invoice workflow (business-workflows §3.4). Must match {@code ck_invoices_status} (Flyway V8). Phase 6 covers the
 * draft lifecycle; submission, decisions, revision and payment-ready arrive with matching and approvals.
 */
public enum InvoiceStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    PAYMENT_READY
}
