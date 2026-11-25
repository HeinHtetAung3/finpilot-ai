package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.demo.application.WorkspaceCleanupService;
import com.finpilot.demo.application.WorkspaceCleanupService.CleanupResult;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;
import com.finpilot.support.isolation.WorkspaceStateDigest;

/**
 * Expiry cleanup (security-design §8) against real PostgreSQL. Workspaces are aged by moving their timestamps back
 * with SQL, so no test waits for real time to pass.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkspaceCleanupIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private WorkspaceCleanupService cleanup;

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @Test
    void expiresAndDeletesOnlyWorkspacesThatAreDue() {
        DemoSession activeVisitor = api.startDemo();
        UUID active = workspace(activeVisitor);
        UUID longExpired = age(api.startDemo(), "6 hours", "2 hours");   // past expiry + grace → delete
        UUID justExpired = age(api.startDemo(), "5 hours", "30 minutes"); // past expiry, within grace → keep
        DemoSession ended = api.startDemo();
        UUID endedNow = workspace(ended);
        api.send("DELETE", "/api/v1/demo/session", ended.token(), ended.csrfToken(), null); // EXPIRED, expires now

        CleanupResult result = cleanup.cleanUp();

        assertThat(result.ran()).isTrue();
        assertThat(status(active)).isEqualTo("ACTIVE");
        assertThat(api.send("GET", "/api/v1/demo/session", activeVisitor.token(), null, null).status())
                .isEqualTo(200);

        assertThat(status(longExpired)).as("deleted").isNull();
        assertThat(WorkspaceStateDigest.of(jdbc, longExpired).values())
                .as("every owned row of the deleted workspace is gone")
                .allSatisfy(digest -> assertThat(digest).startsWith("0:"));

        assertThat(status(justExpired)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT revoke_reason FROM demo_sessions WHERE workspace_id = ?",
                String.class, justExpired)).isEqualTo("WORKSPACE_EXPIRED");
        assertThat(status(endedNow)).as("kept during the grace period").isEqualTo("EXPIRED");

        // A second run finds nothing more for these workspaces.
        cleanup.cleanUp();
        assertThat(status(justExpired)).isEqualTo("EXPIRED");
        assertThat(status(active)).isEqualTo("ACTIVE");
    }

    @Test
    void deletesIdempotencyKeysOlderThan24Hours() {
        UUID workspace = workspace(api.startDemo());
        jdbc.update("""
                INSERT INTO idempotency_keys (workspace_id, idempotency_key, request_hash, created_at)
                VALUES (?, 'old-key-0001', decode(repeat('ab', 32), 'hex'), now() - interval '25 hours'),
                       (?, 'new-key-0001', decode(repeat('cd', 32), 'hex'), now() - interval '1 hour')""",
                workspace, workspace);

        cleanup.cleanUp();

        assertThat(jdbc.queryForList("SELECT idempotency_key FROM idempotency_keys WHERE workspace_id = ?",
                String.class, workspace)).containsExactly("new-key-0001");
    }

    @Test
    void deletesAiUsageOlderThan90DaysAndKeepsTheRest() {
        String insert = "INSERT INTO ai_usage_records (id, operation, provider, model, outcome, created_at)"
                + " VALUES (gen_random_uuid(), 'EXTRACTION', 'retention-test', ?, 'SUCCEEDED', now() - ?::interval)";
        jdbc.update(insert, "old", "91 days");
        jdbc.update(insert, "recent", "89 days");

        cleanup.cleanUp();

        assertThat(jdbc.queryForList("SELECT model FROM ai_usage_records WHERE provider = 'retention-test'",
                String.class)).containsExactly("recent");
    }

    @Test
    void aSecondRunWhileOneIsInProgressSkipsInsteadOfDoubleProcessing() throws Exception {
        ExecutorService otherInstance = Executors.newSingleThreadExecutor();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            // Simulates a run on another instance holding the cleanup lock.
            Future<?> holder = otherInstance.submit(() -> tx.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class,
                        WorkspaceCleanupService.ADVISORY_LOCK_KEY);
                lockHeld.countDown();
                await(release);
            }));
            assertThat(lockHeld.await(10, TimeUnit.SECONDS)).isTrue();

            CleanupResult skipped = cleanup.cleanUp();

            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            assertThat(skipped.ran()).isFalse();
            assertThat(cleanup.cleanUp().ran()).as("runs again once the lock is free").isTrue();
        }
        finally {
            release.countDown();
            otherInstance.shutdownNow();
        }
    }

    /** Moves a workspace's creation and expiry into the past, as if time had passed. */
    private UUID age(DemoSession session, String createdAgo, String expiredAgo) {
        UUID workspace = workspace(session);
        jdbc.update("UPDATE demo_workspaces SET created_at = now() - CAST(? AS interval),"
                + " expires_at = now() - CAST(? AS interval) WHERE id = ?", createdAgo, expiredAgo, workspace);
        return workspace;
    }

    private UUID workspace(DemoSession session) {
        return TestSessions.workspaceOf(jdbc, session.token());
    }

    private String status(UUID workspace) {
        return jdbc.query("SELECT status FROM demo_workspaces WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, workspace);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
