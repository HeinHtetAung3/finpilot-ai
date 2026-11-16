package com.finpilot.demo.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.demo.domain.DemoWorkspaceStatus;
import com.finpilot.demo.persistence.DemoWorkspaceEntity;
import com.finpilot.demo.persistence.DemoWorkspaceRepository;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.TestSessions;
import com.finpilot.support.isolation.SyntheticDataRules;
import com.finpilot.support.isolation.WorkspaceStateDigest;

/**
 * Phase 3 task 3.5 acceptance criteria against real PostgreSQL:
 * deterministic content, synthetic-only e-mail addresses, the 300 ms time budget and the expected seed catalogue.
 * (Rollback on seeder failure: {@link WorkspaceSeedFailureIT}.)
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkspaceSeedIT {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceSeedIT.class);
    private static final Duration SEED_BUDGET = Duration.ofMillis(300);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private WorkspaceSeedService seedService;

    @Autowired
    private DemoWorkspaceRepository workspaces;

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @Test
    void twoNewWorkspacesGetIdenticalSeedContentApartFromIdsAndTimestamps() {
        UUID first = TestSessions.workspaceOf(jdbc, api.startDemo().token());
        UUID second = TestSessions.workspaceOf(jdbc, api.startDemo().token());

        Map<String, List<String>> a = WorkspaceStateDigest.comparableContent(jdbc, first);
        Map<String, List<String>> b = WorkspaceStateDigest.comparableContent(jdbc, second);

        assertThat(a.get("demo_actors")).hasSize(3);
        assertThat(a).isEqualTo(b);
    }

    @Test
    void seededTextContainsOnlyReservedExampleEmailDomains() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());

        List<String> offenders = new ArrayList<>();
        WorkspaceStateDigest.textValues(jdbc, workspace)
                .forEach(value -> offenders.addAll(SyntheticDataRules.nonExampleEmails(value)));

        assertThat(offenders).isEmpty();
    }

    @Test
    void seedMatchesTheCatalogueAndIsAuditedAsSystem() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());

        assertThat(jdbc.queryForObject("SELECT seed_version FROM demo_workspaces WHERE id = ?", Integer.class,
                workspace)).isEqualTo(WorkspaceSeedService.SEED_VERSION);
        assertThat(jdbc.queryForList("""
                SELECT a.actor_key || ':' || string_agg(r.role, ',' ORDER BY r.role COLLATE "C")
                  FROM demo_actors a JOIN demo_actor_roles r ON r.actor_id = a.id
                 WHERE a.workspace_id = ? GROUP BY a.actor_key ORDER BY a.actor_key""", String.class, workspace))
                .containsExactly("APPROVER:APPROVER", "CLERK:AP_CLERK", "MANAGER:APPROVER,AP_CLERK");
        assertThat(jdbc.queryForMap("""
                SELECT actor_display_name, summary FROM audit_logs
                 WHERE workspace_id = ? AND action = 'WORKSPACE_SEEDED'""", workspace))
                .containsEntry("actor_display_name", "SYSTEM")
                .hasEntrySatisfying("summary", s -> assertThat((String) s).contains("identities"));
        assertThat(seedService.seederNames()).first().isEqualTo("identities");
    }

    @Test
    void seedingStaysWithinTheTimeBudget() {
        seedOnce(); // warm-up: first-use costs (JIT, statement preparation) are not representative
        seedOnce();
        List<Long> millis = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            millis.add(seedOnce().toMillis());
        }
        long median = millis.stream().sorted().toList().get(millis.size() / 2);
        log.info("Seed timing (5 runs, ms): {} — median {} ms, budget {} ms", millis, median, SEED_BUDGET.toMillis());

        assertThat(Duration.ofMillis(median)).isLessThan(SEED_BUDGET);
    }

    /** Creates a bare workspace and times only the seed run, in one transaction like a real demo start. */
    private Duration seedOnce() {
        return tx.execute(status -> {
            Instant now = Instant.now();
            DemoWorkspaceEntity workspace = workspaces.save(new DemoWorkspaceEntity(UUID.randomUUID(),
                    WorkspaceSeedService.SEED_VERSION, DemoWorkspaceStatus.ACTIVE, now, now.plusSeconds(3600)));
            long started = System.nanoTime();
            seedService.seed(workspace.getId(), now);
            return Duration.ofNanos(System.nanoTime() - started);
        });
    }
}
