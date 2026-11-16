package com.finpilot.demo.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.demo.domain.DemoWorkspaceStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * JPA mapping of {@code demo_workspaces}. Persistence-layer type only: it is never returned from the API
 * (controllers will expose DTOs). The schema is owned by Flyway; Hibernate only validates this mapping.
 */
@Entity
@Table(name = "demo_workspaces")
public class DemoWorkspaceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "seed_version", nullable = false, updatable = false)
    private int seedVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DemoWorkspaceStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Required by JPA. */
    protected DemoWorkspaceEntity() {
    }

    public DemoWorkspaceEntity(UUID id, int seedVersion, DemoWorkspaceStatus status, Instant createdAt, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.seedVersion = seedVersion;
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public UUID getId() {
        return id;
    }

    public int getSeedVersion() {
        return seedVersion;
    }

    public DemoWorkspaceStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
