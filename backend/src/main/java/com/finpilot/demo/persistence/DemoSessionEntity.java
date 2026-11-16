package com.finpilot.demo.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.demo.domain.SessionRevokeReason;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A visitor's demo session. Stores only the SHA-256 hash of the opaque token.
 * The internal id is never sent to the browser.
 */
@Entity
@Table(name = "demo_sessions")
public class DemoSessionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "active_actor_id", nullable = false)
    private UUID activeActorId;

    @Column(name = "token_hash", nullable = false, length = 32)
    private byte[] tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "absolute_expires_at", nullable = false, updatable = false)
    private Instant absoluteExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoke_reason", length = 30)
    private SessionRevokeReason revokeReason;

    protected DemoSessionEntity() {
    }

    public static DemoSessionEntity start(UUID workspaceId, UUID activeActorId, byte[] tokenHash, Instant now,
            Instant absoluteExpiresAt) {
        DemoSessionEntity session = new DemoSessionEntity();
        session.id = UUID.randomUUID();
        session.workspaceId = Objects.requireNonNull(workspaceId);
        session.activeActorId = Objects.requireNonNull(activeActorId);
        session.tokenHash = tokenHash.clone();
        session.createdAt = now;
        session.lastSeenAt = now;
        session.absoluteExpiresAt = absoluteExpiresAt;
        return session;
    }

    /** Switches the active identity and replaces the token (session id rotation on privilege change). */
    public void switchActor(UUID actorId, byte[] newTokenHash, Instant now) {
        this.activeActorId = Objects.requireNonNull(actorId);
        this.tokenHash = newTokenHash.clone();
        this.lastSeenAt = now;
    }

    /**
     * Workspace reset: the same session continues in a freshly seeded workspace, as the same identity slot, with a
     * new token (the old cookie and CSRF token stop working immediately).
     */
    public void moveToWorkspace(UUID newWorkspaceId, UUID actorId, byte[] newTokenHash, Instant now) {
        this.workspaceId = Objects.requireNonNull(newWorkspaceId);
        switchActor(actorId, newTokenHash, now);
    }

    public void revoke(SessionRevokeReason reason, Instant now) {
        if (revokedAt == null) {
            this.revokedAt = now;
            this.revokeReason = Objects.requireNonNull(reason);
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getActiveActorId() {
        return activeActorId;
    }

    public Instant getAbsoluteExpiresAt() {
        return absoluteExpiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public SessionRevokeReason getRevokeReason() {
        return revokeReason;
    }
}
