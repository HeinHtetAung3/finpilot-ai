package com.finpilot.demo.domain;

/**
 * Lifecycle of a demo workspace. Must stay in sync with {@code ck_demo_workspaces_status} in Flyway V1.
 * Phase 1 minimal set; transitions are defined in Phase 3.
 */
public enum DemoWorkspaceStatus {
    ACTIVE,
    EXPIRED
}
