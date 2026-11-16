package com.finpilot.demo.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

import com.finpilot.demo.domain.ActorKey;

/**
 * Workspace-owned repository: it extends the minimal {@link Repository}, so there is deliberately no unscoped
 * {@code findById}/{@code findAll}. Every lookup needs the server-resolved workspace id.
 */
public interface DemoActorRepository extends Repository<DemoActorEntity, UUID> {

    DemoActorEntity save(DemoActorEntity actor);

    Optional<DemoActorEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    Optional<DemoActorEntity> findByWorkspaceIdAndActorKey(UUID workspaceId, ActorKey actorKey);

    List<DemoActorEntity> findByWorkspaceId(UUID workspaceId);
}
