package com.finpilot.demo.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.finpilot.demo.application.SessionSnapshot;

/**
 * API DTO for the caller's demo session (docs/api-design.md §3.1).
 * Contains no workspace id, session id or token — the client has no use for them.
 */
public record SessionResponse(
        ActorResponse actor,
        List<ActorResponse> availableActors,
        WorkspaceResponse workspace,
        Instant sessionExpiresAt,
        String csrfToken) {

    public record ActorResponse(UUID id, String displayName, String title, List<String> roles) {
    }

    public record WorkspaceResponse(int seedVersion, Instant createdAt, Instant expiresAt) {
    }

    static SessionResponse from(SessionSnapshot snapshot) {
        return new SessionResponse(
                actor(snapshot.actor()),
                snapshot.availableActors().stream().map(SessionResponse::actor).toList(),
                new WorkspaceResponse(snapshot.seedVersion(), snapshot.workspaceCreatedAt(),
                        snapshot.workspaceExpiresAt()),
                snapshot.sessionExpiresAt(),
                snapshot.csrfToken());
    }

    private static ActorResponse actor(SessionSnapshot.ActorView view) {
        return new ActorResponse(view.id(), view.displayName(), view.title(),
                view.roles().stream().map(Enum::name).toList());
    }
}
