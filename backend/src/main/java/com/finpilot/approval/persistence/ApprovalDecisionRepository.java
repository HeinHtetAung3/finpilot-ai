package com.finpilot.approval.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Workspace-owned, append-only repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface ApprovalDecisionRepository extends Repository<ApprovalDecisionEntity, UUID> {

    ApprovalDecisionEntity saveAndFlush(ApprovalDecisionEntity decision);

    List<ApprovalDecisionEntity> findByWorkspaceIdAndApprovalRequestIdIn(UUID workspaceId,
            Collection<UUID> requestIds);
}
