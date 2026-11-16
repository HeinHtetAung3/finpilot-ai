package com.finpilot.demo.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

import jakarta.persistence.LockModeType;

/**
 * Workspace-owned like every other table: lookups need the server-resolved workspace id (from the principal) in
 * addition to the session id. Request authentication uses a dedicated read query
 * (see {@code DemoSessionAuthenticator}).
 */
public interface DemoSessionRepository extends Repository<DemoSessionEntity, UUID> {

    DemoSessionEntity save(DemoSessionEntity session);

    Optional<DemoSessionEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    /** Row lock so concurrent switch/end requests on the same session are serialised. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DemoSessionEntity> findWithLockByWorkspaceIdAndId(UUID workspaceId, UUID id);
}
