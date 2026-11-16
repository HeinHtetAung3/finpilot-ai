package com.finpilot.demo.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

import jakarta.persistence.LockModeType;

/**
 * Sessions are looked up by their internal id taken from the authenticated principal (never from the client).
 * Request authentication uses a dedicated read query instead (see {@code DemoSessionAuthenticator}).
 */
public interface DemoSessionRepository extends Repository<DemoSessionEntity, UUID> {

    DemoSessionEntity save(DemoSessionEntity session);

    Optional<DemoSessionEntity> findById(UUID id);

    /** Row lock so concurrent switch/end requests on the same session are serialised. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DemoSessionEntity> findWithLockById(UUID id);
}
