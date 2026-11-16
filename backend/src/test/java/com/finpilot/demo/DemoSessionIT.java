package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.MessageDigest;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.demo.seed.WorkspaceSeedService;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;

import tools.jackson.databind.JsonNode;

/**
 * Demo session lifecycle over real HTTP against the PostgreSQL test database
 * (docs/security-design.md §12.2 S-1…S-7 and an early I-5 isolation check).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class DemoSessionIT {

    private static final String SESSION = "/api/v1/demo/session";
    private static final String SWITCH = "/api/v1/demo/session/actor";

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
    void startingADemoCreatesWorkspaceIdentitiesAndHardenedCookie() {
        Response response = api.send("POST", "/api/v1/demo/sessions", null, null, null);

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.setCookie()).hasValueSatisfying(cookie -> assertThat(cookie)
                .contains("HttpOnly", "SameSite=Strict", "Path=/", "Max-Age=")
                .doesNotContain("Domain="));

        JsonNode body = response.jsonBody();
        assertThat(body.get("actor").get("title").asString()).isEqualTo("AP Clerk");
        assertThat(body.get("availableActors")).hasSize(3);
        assertThat(body.get("availableActors").findValuesAsString("title"))
                .containsExactly("AP Clerk", "Approver", "Finance Manager");
        assertThat(body.get("workspace").get("seedVersion").asInt()).isEqualTo(WorkspaceSeedService.SEED_VERSION);
        assertThat(body.get("csrfToken").asString()).isNotBlank();
        // Internal identifiers never leave the server.
        assertThat(body.has("workspaceId")).isFalse();
        assertThat(body.has("sessionId")).isFalse();
    }

    @Test
    void databaseStoresOnlyTheTokenHash() throws Exception {
        DemoSession session = api.startDemo();
        byte[] expectedHash = MessageDigest.getInstance("SHA-256").digest(session.token().getBytes());

        List<byte[]> stored = jdbc.queryForList("SELECT token_hash FROM demo_sessions", byte[].class);

        assertThat(stored).anySatisfy(hash -> assertThat(hash).isEqualTo(expectedHash));
        assertThat(stored).allSatisfy(hash -> {
            assertThat(hash).hasSize(32);
            assertThat(new String(hash)).doesNotContain(session.token());
        });
    }

    @Test
    void sessionIsRestoredFromTheCookieWithTheSameCsrfToken() {
        DemoSession session = api.startDemo();

        Response current = api.send("GET", SESSION, session.token(), null, null);

        assertThat(current.status()).isEqualTo(200);
        assertThat(current.jsonBody().get("csrfToken").asString()).isEqualTo(session.csrfToken());
        assertThat(current.jsonBody().get("actor").get("displayName").asString()).isEqualTo("Jordan Lee");
    }

    @Test
    void requestsWithoutAValidSessionAreUnauthorized() {
        String unknownButWellFormed = "A".repeat(43);

        for (String token : new String[] {null, "garbage", unknownButWellFormed}) {
            Response response = api.send("GET", SESSION, token, null, null);
            assertThat(response.status()).as("token %s", token).isEqualTo(401);
            assertThat(response.jsonBody().get("code").asString()).isEqualTo("SESSION_REQUIRED");
        }
    }

    @Test
    void switchingIdentityRequiresCsrfAndRotatesBothTokens() {
        DemoSession session = api.startDemo();
        String approverId = session.actorIdWithTitle("Approver");
        String body = "{\"actorId\":\"" + approverId + "\"}";

        assertThat(api.send("PUT", SWITCH, session.token(), null, body).status()).isEqualTo(403);

        Response switched = api.send("PUT", SWITCH, session.token(), session.csrfToken(), body);
        assertThat(switched.status()).isEqualTo(200);
        assertThat(switched.jsonBody().get("actor").get("roles").get(0).asString()).isEqualTo("APPROVER");
        String newToken = switched.sessionToken().orElseThrow();
        String newCsrf = switched.jsonBody().get("csrfToken").asString();
        assertThat(newToken).isNotEqualTo(session.token());
        assertThat(newCsrf).isNotEqualTo(session.csrfToken());

        // The old cookie is dead immediately; the old CSRF token no longer matches the new session.
        assertThat(api.send("GET", SESSION, session.token(), null, null).status()).isEqualTo(401);
        assertThat(api.send("PUT", SWITCH, newToken, session.csrfToken(), body).status()).isEqualTo(403);
        assertThat(api.send("GET", SESSION, newToken, null, null).jsonBody().get("actor").get("displayName")
                .asString()).isEqualTo("Sam Rivera");
    }

    @Test
    void cannotSwitchToAnIdentityOfAnotherWorkspace() {
        DemoSession visitorA = api.startDemo();
        DemoSession visitorB = api.startDemo();
        String foreignActor = visitorA.actorIdWithTitle("Approver");

        Response response = api.send("PUT", SWITCH, visitorB.token(), visitorB.csrfToken(),
                "{\"actorId\":\"" + foreignActor + "\"}");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body()).doesNotContain(foreignActor);
        assertThat(api.send("GET", SESSION, visitorB.token(), null, null).jsonBody().get("actor").get("title")
                .asString()).isEqualTo("AP Clerk");
    }

    @Test
    void csrfTokenOfAnotherSessionIsRejected() {
        DemoSession visitorA = api.startDemo();
        DemoSession visitorB = api.startDemo();

        Response response = api.send("DELETE", SESSION, visitorB.token(), visitorA.csrfToken(), null);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.jsonBody().get("code").asString()).isEqualTo("CSRF_INVALID");
    }

    @Test
    void endingTheDemoRevokesSessionExpiresWorkspaceAndClearsCookie() {
        DemoSession session = api.startDemo();
        UUID workspaceId = workspaceOf(session);

        Response ended = api.send("DELETE", SESSION, session.token(), session.csrfToken(), null);

        assertThat(ended.status()).isEqualTo(204);
        assertThat(ended.setCookie()).hasValueSatisfying(cookie -> assertThat(cookie).contains("Max-Age=0"));
        assertThat(api.send("GET", SESSION, session.token(), null, null).status()).isEqualTo(401);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT w.status, s.revoke_reason FROM demo_workspaces w JOIN demo_sessions s ON s.workspace_id = w.id"
                        + " WHERE w.id = ?", workspaceId);
        assertThat(row).containsEntry("status", "EXPIRED").containsEntry("revoke_reason", "ENDED_BY_USER");
    }

    @Test
    void startingAgainWithAValidSessionReplacesIt() {
        DemoSession first = api.startDemo();
        UUID firstWorkspace = workspaceOf(first);

        Response second = api.send("POST", "/api/v1/demo/sessions", first.token(), null, null);

        assertThat(second.status()).isEqualTo(201);
        assertThat(api.send("GET", SESSION, first.token(), null, null).status()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT status FROM demo_workspaces WHERE id = ?", String.class,
                firstWorkspace)).isEqualTo("EXPIRED");
    }

    @Test
    void idleAbsoluteAndWorkspaceExpiryAreEnforced() {
        DemoSession idle = api.startDemo();
        jdbc.update("UPDATE demo_sessions SET last_seen_at = now() - interval '61 minutes'"
                + " WHERE workspace_id = ?", workspaceOf(idle));
        assertThat(api.send("GET", SESSION, idle.token(), null, null).status()).isEqualTo(401);

        DemoSession absolute = api.startDemo();
        jdbc.update("UPDATE demo_sessions SET created_at = now() - interval '5 hours',"
                + " absolute_expires_at = now() - interval '1 minute' WHERE workspace_id = ?", workspaceOf(absolute));
        assertThat(api.send("GET", SESSION, absolute.token(), null, null).status()).isEqualTo(401);

        DemoSession expiredWorkspace = api.startDemo();
        jdbc.update("UPDATE demo_workspaces SET status = 'EXPIRED' WHERE id = ?", workspaceOf(expiredWorkspace));
        assertThat(api.send("GET", SESSION, expiredWorkspace.token(), null, null).status()).isEqualTo(401);
    }

    @Test
    void databaseRejectsPointingASessionAtAnotherWorkspacesIdentity() {
        DemoSession visitorA = api.startDemo();
        DemoSession visitorB = api.startDemo();
        UUID foreignActor = UUID.fromString(visitorA.actorIdWithTitle("Approver"));

        assertThatThrownBy(() -> jdbc.update("UPDATE demo_sessions SET active_actor_id = ? WHERE workspace_id = ?",
                foreignActor, workspaceOf(visitorB)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_demo_sessions_active_actor");
    }

    /** Test-only lookup via the token hash, mirroring what the server does. */
    private UUID workspaceOf(DemoSession session) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(session.token().getBytes());
            return jdbc.queryForObject("SELECT workspace_id FROM demo_sessions WHERE token_hash = ?", UUID.class,
                    hash);
        }
        catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
