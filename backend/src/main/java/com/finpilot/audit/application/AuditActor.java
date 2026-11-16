package com.finpilot.audit.application;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.DemoPrincipal;

/**
 * Who performed an audited action, inside which workspace. Built from the authenticated principal (or as SYSTEM
 * for seed/cleanup work) — never from request data.
 *
 * @param actorId {@code null} for SYSTEM
 */
public record AuditActor(UUID workspaceId, UUID actorId, Set<DemoRole> roles) {

    public AuditActor {
        Objects.requireNonNull(workspaceId, "workspaceId");
        roles = Set.copyOf(roles);
    }

    public static AuditActor of(DemoPrincipal principal) {
        return new AuditActor(principal.workspaceId(), principal.actorId(), principal.roles());
    }

    public static AuditActor actor(UUID workspaceId, UUID actorId, Set<DemoRole> roles) {
        return new AuditActor(workspaceId, Objects.requireNonNull(actorId, "actorId"), roles);
    }

    public static AuditActor system(UUID workspaceId) {
        return new AuditActor(workspaceId, null, Set.of());
    }

    public boolean isSystem() {
        return actorId == null;
    }

    /** Stable snapshot text in role declaration order, e.g. {@code AP_CLERK,APPROVER} or {@code SYSTEM}. */
    String rolesSnapshot() {
        return isSystem() ? "SYSTEM"
                : roles.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }
}
