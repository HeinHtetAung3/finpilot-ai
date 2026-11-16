package com.finpilot.invoice.domain;

/** How a draft was created; AI output only ever becomes a draft after a human confirms it (BR-13). */
public enum InvoiceSource {
    MANUAL,
    AI_EXTRACTION
}
