package com.finpilot.demo.domain;

/** Why a session stopped being valid. Must match {@code ck_demo_sessions_revoke_reason} (Flyway V2). */
public enum SessionRevokeReason {
    /** Visitor clicked "End demo". */
    ENDED_BY_USER,
    /** Visitor started a new demo while holding this session. */
    REPLACED,
    /** Workspace reached its expiry (cleanup job, slice 5). */
    WORKSPACE_EXPIRED
}
