package com.finpilot.demo.seed;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;

/**
 * Runs every {@link WorkspaceSeeder} for a newly created workspace (Phase 3, task 3.5).
 *
 * <p>{@link Propagation#MANDATORY}: seeding only happens inside the transaction that creates the workspace and
 * session. If any seeder fails, the whole demo start rolls back — no half-seeded workspace can exist.
 */
@Service
public class WorkspaceSeedService {

    /**
     * Version of the synthetic data set, stored on every workspace. Bump it whenever any seeder's content changes, so a
     * workspace always tells which data set it started from.
     * <ul>
     *   <li>1 — three demo identities (AP Clerk, Approver, Finance Manager).</li>
     *   <li>2 — plus four fictional suppliers, one inactive (Phase 4).</li>
     *   <li>3 — plus five purchase orders: PO-000001..4 issued, PO-000005 draft (Phase 5).</li>
     *   <li>4 — plus goods receipts: PO-000001/3/4 fully received, PO-000002 6 of 10 (Phase 5).</li>
     *   <li>5 — plus three draft invoices for the matching scenarios (Phase 6).</li>
     *   <li>6 — plus a matching run on each draft: AP-000001 matched, AP-000002/3 with open exceptions (Phase 7).</li>
     *   <li>7 — plus AP-000004/5 on PO-000001, submitted by the AP Clerk and the Finance Manager (Phase 8).</li>
     * </ul>
     * Every version must have a row in {@code demo_seed_versions} (Flyway V6+): bump both together.
     */
    public static final int SEED_VERSION = 8;

    private static final Logger log = LoggerFactory.getLogger(WorkspaceSeedService.class);

    private final List<WorkspaceSeeder> seeders;
    private final AuditService audit;

    public WorkspaceSeedService(List<WorkspaceSeeder> seeders, AuditService audit) {
        this.seeders = seeders.stream().sorted(Comparator.comparingInt(WorkspaceSeeder::order)).toList();
        this.audit = audit;
        requireUniqueOrders(this.seeders);
    }

    /** Seeds {@code workspaceId}; returns the context so callers can read published outputs (e.g. identities). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SeedContext seed(UUID workspaceId, Instant createdAt) {
        SeedContext context = new SeedContext(workspaceId, createdAt, SEED_VERSION);
        long started = System.nanoTime();
        for (WorkspaceSeeder seeder : seeders) {
            seeder.seed(context);
        }
        String names = seeders.stream().map(WorkspaceSeeder::name).collect(Collectors.joining(", "));
        audit.record(AuditActor.system(workspaceId),
                AuditEvent.of("WORKSPACE_SEEDED", "DEMO_WORKSPACE")
                        .entity(workspaceId, "seed v" + SEED_VERSION)
                        .summary("Synthetic demo data created (seed version " + SEED_VERSION + ": " + names + ")")
                        .build());
        log.info("demo.workspace.seeded version={} seeders={} durationMs={}", SEED_VERSION, seeders.size(),
                (System.nanoTime() - started) / 1_000_000);
        return context;
    }

    /** Seeders in execution order (exposed for tests and documentation). */
    public List<String> seederNames() {
        return seeders.stream().map(WorkspaceSeeder::name).toList();
    }

    private static void requireUniqueOrders(List<WorkspaceSeeder> seeders) {
        Set<Integer> seen = new HashSet<>();
        for (WorkspaceSeeder seeder : seeders) {
            if (!seen.add(seeder.order())) {
                throw new IllegalStateException("Two workspace seeders share order " + seeder.order()
                        + "; seed order must be explicit");
            }
        }
    }
}
