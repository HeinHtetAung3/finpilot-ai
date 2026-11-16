package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

/**
 * Workspace reset (Phase 3 task 3.6) over real HTTP and PostgreSQL. Cross-workspace isolation of reset (I-8) is in
 * the isolation catalogue; rollback on failure is in {@link WorkspaceResetFailureIT}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkspaceResetIT {

    private static final String RESET = "/api/v1/demo/workspace/reset";
    private static final String RESET_BODY = "{\"confirmation\":\"RESET\"}";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @Test
    void resetGivesAFreshWorkspaceAsTheSameIdentityWithRotatedTokens() {
        DemoSession manager = switchTo(api.startDemo(), "Finance Manager");
        UUID oldWorkspace = TestSessions.workspaceOf(jdbc, manager.token());
        List<String> oldActorIds = manager.body().get("availableActors").findValuesAsString("id");

        Response reset = api.send("POST", RESET, manager.token(), manager.csrfToken(), RESET_BODY);

        assertThat(reset.status()).isEqualTo(200);
        DemoSession fresh = DemoSession.from(reset);
        assertThat(fresh.body().get("actor").get("title").asString()).isEqualTo("Finance Manager");
        assertThat(fresh.token()).isNotEqualTo(manager.token());
        assertThat(fresh.csrfToken()).isNotEqualTo(manager.csrfToken());
        assertThat(fresh.body().get("availableActors").findValuesAsString("id"))
                .hasSize(3).doesNotContainAnyElementsOf(oldActorIds);

        // Old credentials are dead; the old workspace is expired and its identities are unreachable.
        assertThat(api.send("GET", "/api/v1/demo/session", manager.token(), null, null).status()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT status FROM demo_workspaces WHERE id = ?", String.class,
                oldWorkspace)).isEqualTo("EXPIRED");
        assertThat(api.send("PUT", "/api/v1/demo/session/actor", fresh.token(), fresh.csrfToken(),
                "{\"actorId\":\"" + oldActorIds.get(0) + "\"}").status()).isEqualTo(404);

        // A reset never extends the demo: the new workspace expires with the session.
        assertThat(Instant.parse(fresh.body().get("workspace").get("expiresAt").asString()))
                .isEqualTo(Instant.parse(fresh.body().get("sessionExpiresAt").asString()));
        assertThat(fresh.body().get("sessionExpiresAt").asString())
                .isEqualTo(manager.body().get("sessionExpiresAt").asString());
    }

    @Test
    void newWorkspaceAuditRecordsTheSeedAndTheResetReferencingThePreviousWorkspace() {
        DemoSession session = api.startDemo();
        UUID oldWorkspace = TestSessions.workspaceOf(jdbc, session.token());

        DemoSession fresh = DemoSession.from(api.send("POST", RESET, session.token(), session.csrfToken(), RESET_BODY));
        UUID newWorkspace = TestSessions.workspaceOf(jdbc, fresh.token());

        assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE workspace_id = ?", String.class,
                newWorkspace)).containsExactlyInAnyOrder("WORKSPACE_SEEDED", "WORKSPACE_RESET");
        assertThat(jdbc.queryForMap("""
                SELECT entity_id, actor_display_name, summary FROM audit_logs
                 WHERE workspace_id = ? AND action = 'WORKSPACE_RESET'""", newWorkspace))
                .containsEntry("entity_id", oldWorkspace)
                .containsEntry("actor_display_name", "Jordan Lee")
                .hasEntrySatisfying("summary", s -> assertThat((String) s).contains("previous workspace had 2"));
        // The old trail stays until cleanup deletes the old workspace after the grace period.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ?", Integer.class,
                oldWorkspace)).isEqualTo(2);
    }

    @Test
    void resetNeedsTheExactConfirmationWordAndACsrfToken() {
        DemoSession session = api.startDemo();
        UUID workspace = TestSessions.workspaceOf(jdbc, session.token());

        Response wrongWord = api.send("POST", RESET, session.token(), session.csrfToken(),
                "{\"confirmation\":\"reset\"}");
        assertThat(wrongWord.status()).isEqualTo(400);
        assertThat(wrongWord.jsonBody().get("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(api.send("POST", RESET, session.token(), session.csrfToken(), "{}").status()).isEqualTo(400);
        assertThat(api.send("POST", RESET, session.token(), null, RESET_BODY).status()).isEqualTo(403);

        assertThat(TestSessions.workspaceOf(jdbc, session.token())).isEqualTo(workspace);
        assertThat(jdbc.queryForObject("SELECT status FROM demo_workspaces WHERE id = ?", String.class, workspace))
                .isEqualTo("ACTIVE");
    }

    @Test
    void resetsArePerSessionRateLimited() {
        DemoSession session = api.startDemo();
        for (int i = 1; i <= 10; i++) {
            Response reset = api.send("POST", RESET, session.token(), session.csrfToken(), RESET_BODY);
            assertThat(reset.status()).as("reset %d", i).isEqualTo(200);
            session = DemoSession.from(reset);
        }

        Response limited = api.send("POST", RESET, session.token(), session.csrfToken(), RESET_BODY);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.jsonBody().get("code").asString()).isEqualTo("RATE_LIMITED");
        assertThat(api.send("GET", "/api/v1/demo/session", session.token(), null, null).status()).isEqualTo(200);
    }

    private DemoSession switchTo(DemoSession session, String title) {
        return DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}"));
    }
}
