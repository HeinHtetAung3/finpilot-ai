package com.finpilot.invoice.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.demo.application.WorkspacesDeletedEvent;

/**
 * Removes the uploaded documents of deleted workspaces from {@link DocumentStorage} once the cleanup transaction has
 * committed (the rows went with the workspace through the cascade). A failure leaves orphan files, never dangling
 * rows; only counts are logged.
 */
@Component
public class InvoiceDocumentCleanup {

    private static final Logger log = LoggerFactory.getLogger(InvoiceDocumentCleanup.class);

    private final DocumentStorage storage;

    public InvoiceDocumentCleanup(DocumentStorage storage) {
        this.storage = storage;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onWorkspacesDeleted(WorkspacesDeletedEvent event) {
        int files = 0;
        int failures = 0;
        for (UUID workspaceId : event.workspaceIds()) {
            try {
                files += storage.deleteWorkspace(workspaceId);
            }
            catch (RuntimeException ex) {
                failures++;
            }
        }
        log.info("documents.cleanup workspaces={} filesDeleted={} failures={}", event.workspaceIds().size(), files,
                failures);
    }
}
