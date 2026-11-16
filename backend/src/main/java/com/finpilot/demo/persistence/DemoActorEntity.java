package com.finpilot.demo.persistence;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.domain.DemoRole;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** A demo identity (clerk, approver, manager) inside one workspace. Persistence type only. */
@Entity
@Table(name = "demo_actors")
public class DemoActorEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_key", nullable = false, updatable = false, length = 30)
    private ActorKey actorKey;

    @Column(name = "display_name", nullable = false, length = 80)
    private String displayName;

    @Column(name = "title", nullable = false, length = 80)
    private String title;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "demo_actor_roles", joinColumns = @JoinColumn(name = "actor_id"))
    private Set<DemoActorRoleAssignment> roleAssignments = new HashSet<>();

    protected DemoActorEntity() {
    }

    /** Creates an actor for a seeded identity slot, with that slot's roles. */
    public static DemoActorEntity seeded(UUID workspaceId, ActorKey key, Instant now) {
        DemoActorEntity actor = new DemoActorEntity();
        actor.id = UUID.randomUUID();
        actor.workspaceId = Objects.requireNonNull(workspaceId);
        actor.actorKey = key;
        actor.displayName = key.displayName();
        actor.title = key.title();
        actor.createdAt = now;
        key.roles().forEach(role -> actor.roleAssignments.add(new DemoActorRoleAssignment(role, workspaceId)));
        return actor;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public ActorKey getActorKey() {
        return actorKey;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getTitle() {
        return title;
    }

    public Set<DemoRole> getRoles() {
        Set<DemoRole> roles = EnumSet.noneOf(DemoRole.class);
        roleAssignments.forEach(assignment -> roles.add(assignment.getRole()));
        return roles;
    }
}
