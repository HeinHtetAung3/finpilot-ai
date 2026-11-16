package com.finpilot.demo.persistence;

import java.util.Objects;
import java.util.UUID;

import com.finpilot.demo.domain.DemoRole;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/**
 * One row of {@code demo_actor_roles}. Carries {@code workspace_id} so the composite FK
 * (workspace_id, actor_id) → demo_actors can be enforced by PostgreSQL.
 */
@Embeddable
public class DemoActorRoleAssignment {

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private DemoRole role;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    protected DemoActorRoleAssignment() {
    }

    DemoActorRoleAssignment(DemoRole role, UUID workspaceId) {
        this.role = Objects.requireNonNull(role);
        this.workspaceId = Objects.requireNonNull(workspaceId);
    }

    public DemoRole getRole() {
        return role;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DemoActorRoleAssignment that && role == that.role
                && Objects.equals(workspaceId, that.workspaceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(role, workspaceId);
    }
}
