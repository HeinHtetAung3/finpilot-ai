package com.finpilot.demo.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.finpilot.demo.domain.DemoRole;

/**
 * Application-level view of the caller's session, mapped to the API DTO by the controller.
 * Deliberately contains no workspace id, session id or token.
 */
public record SessionSnapshot(
        ActorView actor,
        List<ActorView> availableActors,
        int seedVersion,
        Instant workspaceCreatedAt,
        Instant workspaceExpiresAt,
        Instant sessionExpiresAt,
        String csrfToken) {

    public record ActorView(UUID id, String displayName, String title, List<DemoRole> roles) {
    }
}
