package com.finpilot.apexception.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface ApExceptionEventRepository extends Repository<ApExceptionEventEntity, UUID> {

    ApExceptionEventEntity save(ApExceptionEventEntity event);

    List<ApExceptionEventEntity> findByWorkspaceIdAndExceptionIdOrderByOccurredAtAscIdAsc(UUID workspaceId,
            UUID exceptionId);

    /** Note counts for a page of exceptions in one query. */
    @Query("""
            SELECT e.exceptionId AS exceptionId, COUNT(e) AS notes FROM ApExceptionEventEntity e
             WHERE e.workspaceId = :workspaceId AND e.exceptionId IN :ids AND e.eventType = 'NOTE_ADDED'
             GROUP BY e.exceptionId
            """)
    List<NoteCount> countNotesByWorkspaceIdAndExceptionIds(@Param("workspaceId") UUID workspaceId,
            @Param("ids") Collection<UUID> ids);

    interface NoteCount {
        UUID getExceptionId();

        long getNotes();
    }
}
