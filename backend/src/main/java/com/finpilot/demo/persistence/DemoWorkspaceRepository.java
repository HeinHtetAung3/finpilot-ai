package com.finpilot.demo.persistence;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.finpilot.demo.domain.DemoWorkspaceStatus;

/**
 * Repository for workspaces themselves (the tenant root). Workspace-<em>owned</em> repositories added in
 * later phases must always filter by the server-resolved workspace id instead of exposing bare findById.
 */
public interface DemoWorkspaceRepository extends JpaRepository<DemoWorkspaceEntity, UUID> {

    /** Used for the global capacity cap on concurrently active demos. */
    long countByStatusAndExpiresAtAfter(DemoWorkspaceStatus status, Instant now);
}
