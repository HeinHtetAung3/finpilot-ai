package com.finpilot.demo.application;

import java.util.List;
import java.util.UUID;

/**
 * Published by {@link WorkspaceCleanupService} inside its transaction, for the workspaces it deleted. Database rows
 * are already gone through the cascade; listeners remove what lives elsewhere (e.g. uploaded documents) and must use
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}.
 */
public record WorkspacesDeletedEvent(List<UUID> workspaceIds) {

    public WorkspacesDeletedEvent {
        workspaceIds = List.copyOf(workspaceIds);
    }
}
