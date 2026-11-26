package com.finpilot.demo.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link WorkspaceCleanupService} on a fixed delay inside the monolith — no extra infrastructure. Disabled in the
 * integration-test profile (tests call the service directly with controlled data) and switchable per environment via
 * {@code finpilot.demo.cleanup.enabled}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "finpilot.demo.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WorkspaceCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceCleanupJob.class);

    private final WorkspaceCleanupService cleanup;
    private final OrphanDocumentSweep sweep;

    public WorkspaceCleanupJob(WorkspaceCleanupService cleanup, OrphanDocumentSweep sweep) {
        this.cleanup = cleanup;
        this.sweep = sweep;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "${finpilot.demo.cleanup.interval:PT10M}")
    void run() {
        try {
            cleanup.cleanUp();
        }
        catch (RuntimeException ex) {
            // Never let one failed run stop future runs; the next run retries the same work.
            log.error("demo.cleanup.failed", ex);
        }
        try {
            sweep.sweep();
        }
        catch (RuntimeException ex) {
            log.error("documents.sweep.failed", ex);
        }
    }
}
