package com.finpilot.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.audit.application.AuditTrail;
import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.persistence.DemoActorEntity;
import com.finpilot.demo.persistence.DemoActorRepository;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;

/**
 * Audit trail guarantees against real PostgreSQL: session events are recorded with actor snapshots, rows cannot
 * be updated, and an audit row lives or dies with its business transaction.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class AuditLogIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuditService audit;

    @Autowired
    private AuditTrail trail;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private DemoActorRepository actors;

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @Test
    void sessionLifecycleIsAuditedWithActorSnapshotsAndRequestIds() {
        DemoSession session = api.startDemo();
        UUID workspace = TestSessions.workspaceOf(jdbc, session.token());
        api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle("Finance Manager") + "\"}");

        List<Map<String, Object>> events = jdbc.queryForList("""
                SELECT action, actor_display_name, actor_roles, summary, changes::text AS changes, request_id
                  FROM audit_logs WHERE workspace_id = ? AND action <> 'WORKSPACE_SEEDED'
                 ORDER BY occurred_at, seq""", workspace);

        assertThat(events).extracting(e -> e.get("action")).containsExactly("SESSION_STARTED", "ACTOR_SWITCHED");
        assertThat(events.get(0)).containsEntry("actor_display_name", "Jordan Lee")
                .containsEntry("actor_roles", "AP_CLERK");
        assertThat(events.get(1)).containsEntry("actor_display_name", "Jordan Lee");
        assertThat((String) events.get(1).get("summary")).contains("Morgan Diaz");
        assertThat((String) events.get(1).get("changes"))
                .contains("\"identity\"", "\"Jordan Lee\"", "\"Morgan Diaz\"");
        assertThat(events).allSatisfy(e -> assertThat(e.get("request_id")).isNotNull());
        // Never any session token or CSRF value in the trail.
        assertThat(events.toString()).doesNotContain(session.token(), session.csrfToken());
    }

    /** Regression: events of one clock tick were ordered by their random id (V13 added the sequence). */
    @Test
    void eventsOfTheSameInstantKeepTheirOrder() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());
        UUID entity = UUID.randomUUID();
        for (int i = 0; i < 20; i++) {
            jdbc.update("INSERT INTO audit_logs (id, workspace_id, actor_display_name, actor_roles, action, entity_type,"
                    + " entity_id, summary, occurred_at) VALUES (gen_random_uuid(), ?, 'SYSTEM', 'SYSTEM', 'TEST_EVENT',"
                    + " 'TEST', ?, ?, '2026-01-01T00:00:00Z')", workspace, entity, "event " + i);
        }

        List<String> oldestFirst = trail.forEntity(workspace, "TEST", entity).stream()
                .map(AuditTrail.Entry::summary).toList();
        List<String> newestFirst = trail.search(workspace, new AuditTrail.Filter("TEST", entity, null, null, null, null),
                PageRequest.of(0, 50)).map(e -> e.entry().summary()).getContent();

        assertThat(oldestFirst).containsExactlyElementsOf(
                java.util.stream.IntStream.range(0, 20).mapToObj(i -> "event " + i).toList());
        assertThat(newestFirst).containsExactlyElementsOf(oldestFirst.reversed());
    }

    @Test
    void auditRowsCannotBeUpdated() {
        DemoSession session = api.startDemo();
        UUID workspace = TestSessions.workspaceOf(jdbc, session.token());

        assertThatThrownBy(() -> jdbc.update("UPDATE audit_logs SET summary = 'rewritten' WHERE workspace_id = ?",
                workspace))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void auditRowRollsBackWithItsBusinessTransaction() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());
        int before = count(workspace);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            audit.record(AuditActor.system(workspace),
                    AuditEvent.of("TEST_EVENT", "TEST").summary("written, then rolled back").build());
            throw new IllegalStateException("business rule failed after auditing");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(count(workspace)).isEqualTo(before);
    }

    /** Regression: found by mutation-testing the isolation suite (a raw Hibernate exception became HTTP 500). */
    @Test
    void constraintViolationsFlushedByAuditAreTranslatedForA409() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());
        UUID nonExistentWorkspace = UUID.randomUUID();

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            actors.save(DemoActorEntity.seeded(nonExistentWorkspace, ActorKey.CLERK, Instant.now()));
            audit.record(AuditActor.system(workspace),
                    AuditEvent.of("TEST_EVENT", "TEST").summary("flush hits the FK violation").build());
        })).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void auditCanOnlyBeWrittenInsideATransaction() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());

        assertThatThrownBy(() -> audit.record(AuditActor.system(workspace),
                AuditEvent.of("TEST_EVENT", "TEST").summary("no transaction").build()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void systemEventsAreRecordedWithoutAnActor() {
        UUID workspace = TestSessions.workspaceOf(jdbc, api.startDemo().token());

        tx.executeWithoutResult(status -> audit.record(AuditActor.system(workspace),
                AuditEvent.of("SEED_APPLIED", "DEMO_WORKSPACE").summary("Seed applied").build()));

        Map<String, Object> row = jdbc.queryForMap("SELECT actor_id, actor_display_name, actor_roles FROM audit_logs"
                + " WHERE workspace_id = ? AND action = 'SEED_APPLIED'", workspace);
        assertThat(row).containsEntry("actor_id", null).containsEntry("actor_display_name", "SYSTEM")
                .containsEntry("actor_roles", "SYSTEM");
    }

    private int count(UUID workspace) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ?", Integer.class,
                workspace);
    }
}
