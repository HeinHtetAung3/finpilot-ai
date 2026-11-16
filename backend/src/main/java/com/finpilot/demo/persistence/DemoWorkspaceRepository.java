package com.finpilot.demo.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for workspaces themselves (the tenant root). Workspace-<em>owned</em> repositories added in
 * later phases must always filter by the server-resolved workspace id instead of exposing bare findById.
 */
public interface DemoWorkspaceRepository extends JpaRepository<DemoWorkspaceEntity, UUID> {
}
