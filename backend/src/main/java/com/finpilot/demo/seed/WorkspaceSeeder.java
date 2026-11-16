package com.finpilot.demo.seed;

/**
 * Contributes one module's synthetic demo records to a new workspace (Phase 3, task 3.5).
 *
 * <p>Every module that owns demo data (identities now; suppliers, purchase orders, invoices later) provides one
 * seeder bean. {@link WorkspaceSeedService} runs all of them in {@link #order()} inside the transaction that creates
 * the workspace, so a demo either starts with complete data or not at all.
 *
 * <p>Rules for implementations (checked by {@code WorkspaceSeedIT}):
 * <ul>
 *   <li><b>Deterministic:</b> fixed records; dates relative to {@link SeedContext#createdAt()}; no randomness except
 *       generated ids.</li>
 *   <li><b>Synthetic only:</b> fictional names; e-mail addresses only on reserved example domains.</li>
 *   <li><b>Fast:</b> the whole seed must stay well under the 300 ms budget (it runs on the "Try the demo" click).</li>
 *   <li><b>Versioned:</b> changing seed content means bumping {@link WorkspaceSeedService#SEED_VERSION}.</li>
 * </ul>
 */
public interface WorkspaceSeeder {

    /** Lower runs first; must be unique. Leave gaps (100, 200, ...) so modules can slot in between. */
    int order();

    /** A short stable name for logs and the seed audit event, e.g. {@code identities}. */
    String name();

    void seed(SeedContext context);
}
