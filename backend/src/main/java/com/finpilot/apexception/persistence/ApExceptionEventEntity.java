package com.finpilot.apexception.persistence;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/** One entry of an exception's append-only timeline (opened, note, assigned, resolved). */
@Entity
@Immutable
@Table(name = "ap_exception_events")
public class ApExceptionEventEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "exception_id", nullable = false, updatable = false)
    private UUID exceptionId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 20)
    private String eventType;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Column(name = "note", updatable = false, length = 1000)
    private String note;

    @Column(name = "assigned_to_actor_id", updatable = false)
    private UUID assignedToActorId;

    @Column(name = "matching_run_id", updatable = false)
    private UUID matchingRunId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Transient
    private boolean isNew = true;

    protected ApExceptionEventEntity() {
    }

    private static ApExceptionEventEntity of(UUID workspaceId, UUID exceptionId, String type, Instant now) {
        ApExceptionEventEntity e = new ApExceptionEventEntity();
        e.id = UUID.randomUUID();
        e.workspaceId = workspaceId;
        e.exceptionId = exceptionId;
        e.eventType = type;
        e.occurredAt = now;
        return e;
    }

    /** Opened or resolved by a matching run (SYSTEM: the run records who started it). */
    public static ApExceptionEventEntity byRun(UUID workspaceId, UUID exceptionId, String type, UUID runId,
            Instant now) {
        ApExceptionEventEntity e = of(workspaceId, exceptionId, type, now);
        e.matchingRunId = runId;
        return e;
    }

    public static ApExceptionEventEntity note(UUID workspaceId, UUID exceptionId, UUID actorId, String note,
            Instant now) {
        ApExceptionEventEntity e = of(workspaceId, exceptionId, "NOTE_ADDED", now);
        e.actorId = actorId;
        e.note = note;
        return e;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markStored() {
        isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getExceptionId() {
        return exceptionId;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getNote() {
        return note;
    }

    public UUID getMatchingRunId() {
        return matchingRunId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
