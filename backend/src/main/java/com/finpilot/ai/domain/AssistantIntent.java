package com.finpilot.ai.domain;

/**
 * The questions the assistant can answer. Each one is answered by code from workspace-scoped read services; nothing
 * outside this list is answered (BR-14).
 */
public enum AssistantIntent {
    /** Invoices with open exceptions, and why. */
    BLOCKED_INVOICES,
    /** Invoices waiting for an approver. */
    PENDING_APPROVALS,
    /** Open invoices that are overdue or due within the next days. */
    DUE_SOON,
    /** One invoice by reference (AP-000001). */
    INVOICE_STATUS,
    /** One purchase order by number (PO-000001). */
    PURCHASE_ORDER_STATUS,
    /** The invoices of one supplier. */
    SUPPLIER_INVOICES,
    /** A request to act or to judge (approve, pay, "should I"): declined. */
    UNSUPPORTED_REQUEST,
    /** Anything else: declined with example questions. */
    OUT_OF_SCOPE
}
