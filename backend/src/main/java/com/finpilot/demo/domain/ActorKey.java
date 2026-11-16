package com.finpilot.demo.domain;

import java.util.Set;

/**
 * Stable identity slot inside a workspace. Used to keep "the same identity" across a workspace reset and to
 * order identities consistently. Must match {@code ck_demo_actors_actor_key} (Flyway V2).
 *
 * <p>Seeded identities are fictional (see docs/business-workflows.md §1). The Finance Manager holds both roles
 * so that the maker-checker <em>identity</em> rule (decider ≠ submitter) is demonstrable, not just the role rule.
 */
public enum ActorKey {
    CLERK("Jordan Lee", "AP Clerk", Set.of(DemoRole.AP_CLERK)),
    APPROVER("Sam Rivera", "Approver", Set.of(DemoRole.APPROVER)),
    MANAGER("Morgan Diaz", "Finance Manager", Set.of(DemoRole.AP_CLERK, DemoRole.APPROVER));

    private final String displayName;
    private final String title;
    private final Set<DemoRole> roles;

    ActorKey(String displayName, String title, Set<DemoRole> roles) {
        this.displayName = displayName;
        this.title = title;
        this.roles = roles;
    }

    public String displayName() {
        return displayName;
    }

    public String title() {
        return title;
    }

    public Set<DemoRole> roles() {
        return roles;
    }
}
