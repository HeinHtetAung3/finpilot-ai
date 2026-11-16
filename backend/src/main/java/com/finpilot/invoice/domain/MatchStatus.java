package com.finpilot.invoice.domain;

/** Cached outcome of the latest deterministic matching run (decision D-G2). Must match {@code ck_invoices_match_status}. */
public enum MatchStatus {
    NOT_RUN,
    MATCHED,
    EXCEPTION,
    /** The draft changed after the last run (WF-35), so the result no longer describes it. */
    OUTDATED
}
