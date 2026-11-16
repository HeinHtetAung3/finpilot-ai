package com.finpilot.common.sequence;

/** Document number series. Must match {@code ck_workspace_sequences_name} (Flyway V3). */
public enum DocumentSequence {
    PURCHASE_ORDER("PO"),
    GOODS_RECEIPT("GR"),
    INVOICE("AP");

    private final String prefix;

    DocumentSequence(String prefix) {
        this.prefix = prefix;
    }

    public String format(long value) {
        return "%s-%06d".formatted(prefix, value);
    }
}
