package com.finpilot.security;

import java.util.Set;
import java.util.UUID;

import com.finpilot.demo.domain.DemoRole;

/**
 * Who is calling, resolved <b>server-side</b> from the session cookie on every request.
 * This is the only source of the workspace id for any business operation — clients never supply it.
 *
 * @param tokenHash SHA-256 of the session token (internal; used to derive the CSRF token, never serialised)
 */
public record DemoPrincipal(UUID sessionId, UUID workspaceId, UUID actorId, Set<DemoRole> roles, byte[] tokenHash) {

    public DemoPrincipal {
        roles = Set.copyOf(roles);
        tokenHash = tokenHash.clone();
    }

    public boolean hasRole(DemoRole role) {
        return roles.contains(role);
    }

    @Override
    public byte[] tokenHash() {
        return tokenHash.clone();
    }

    @Override
    public String toString() {
        return "DemoPrincipal[actorId=" + actorId + ", roles=" + roles + "]";
    }
}
