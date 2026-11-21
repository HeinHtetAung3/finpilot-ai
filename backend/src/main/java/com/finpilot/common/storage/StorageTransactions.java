package com.finpilot.common.storage;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Keeps files and database rows consistent although storage is not transactional:
 * <ul>
 *   <li>a file written during a transaction is removed again if that transaction rolls back (no orphan files for
 *       rows that never existed);</li>
 *   <li>files whose rows are deleted are removed only <em>after</em> the commit (a rolled-back delete never loses a
 *       file its surviving row still points to).</li>
 * </ul>
 * A failed after-commit delete leaves an orphan file, never a dangling row; only counts are logged.
 */
public final class StorageTransactions {

    private static final Logger log = LoggerFactory.getLogger(StorageTransactions.class);

    private StorageTransactions() {
    }

    public static void deleteOnRollback(DocumentStorage storage, String key) {
        requireTransaction();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    safeDelete(storage, List.of(key));
                }
            }
        });
    }

    public static void deleteAfterCommit(DocumentStorage storage, List<String> keys) {
        if (keys.isEmpty()) {
            return;
        }
        requireTransaction();
        List<String> copy = List.copyOf(keys);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                safeDelete(storage, copy);
            }
        });
    }

    private static void safeDelete(DocumentStorage storage, List<String> keys) {
        int failed = 0;
        for (String key : keys) {
            try {
                storage.delete(key);
            }
            catch (RuntimeException ex) {
                failed++;
            }
        }
        if (failed > 0) {
            log.warn("documents.storage.delete-failed count={}", failed);
        }
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Storage changes must run inside a transaction");
        }
    }
}
