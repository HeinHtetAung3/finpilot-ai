package com.finpilot.demo.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.finpilot.common.storage.DocumentReferences;
import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.common.storage.DocumentStorage.StoredObject;

/**
 * Removes stored files that nothing points to any more (security-design §10, open item since Phase 6). They arise only
 * when a delete after the commit fails, e.g. the disk was briefly unavailable: the row is gone, the file stayed.
 *
 * <ul>
 *   <li>A file is deleted when its workspace no longer exists, or when no module claims its key
 *       ({@link DocumentReferences}).</li>
 *   <li>Files changed within the last hour are never touched: an upload writes its file before its transaction
 *       commits, so a new file without a row may simply not be committed yet.</li>
 *   <li>Idempotent and safe to run on several instances at once; only counts are logged.</li>
 * </ul>
 */
@Service
public class OrphanDocumentSweep {

    static final Duration GRACE = Duration.ofHours(1);
    private static final Logger log = LoggerFactory.getLogger(OrphanDocumentSweep.class);

    private final DocumentStorage storage;
    private final List<DocumentReferences> references;
    private final JdbcClient jdbc;
    private final Clock clock;

    public OrphanDocumentSweep(DocumentStorage storage, List<DocumentReferences> references, JdbcClient jdbc,
            Clock clock) {
        this.storage = storage;
        this.references = references;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Result(int checked, int deleted, int failures) {
    }

    public Result sweep() {
        Instant cutoff = clock.instant().minus(GRACE);
        // Listed first, then the rows: a file uploaded meanwhile is newer than the cutoff anyway.
        List<StoredObject> objects = storage.list();
        Set<UUID> workspaces = new HashSet<>(jdbc.sql("SELECT id FROM demo_workspaces").query(UUID.class).list());
        Set<String> inUse = new HashSet<>();
        references.forEach(r -> inUse.addAll(r.keysInUse()));

        int deleted = 0;
        int failures = 0;
        for (StoredObject object : objects) {
            if (object.modifiedAt().isAfter(cutoff)
                    || workspaces.contains(object.workspaceId()) && inUse.contains(object.key())) {
                continue;
            }
            try {
                storage.delete(object.key());
                deleted++;
            }
            catch (RuntimeException ex) {
                failures++;
            }
        }
        // The folder of a deleted workspace goes once all its files are gone (none was within the grace period).
        Set<UUID> recent = new HashSet<>();
        objects.stream().filter(o -> o.modifiedAt().isAfter(cutoff)).forEach(o -> recent.add(o.workspaceId()));
        objects.stream().map(StoredObject::workspaceId).distinct()
                .filter(id -> !workspaces.contains(id) && !recent.contains(id))
                .forEach(id -> {
                    try {
                        storage.deleteWorkspace(id);
                    }
                    catch (RuntimeException ex) {
                        // The next run tries again.
                    }
                });
        log.info("documents.sweep checked={} deleted={} failures={}", objects.size(), deleted, failures);
        return new Result(objects.size(), deleted, failures);
    }
}
