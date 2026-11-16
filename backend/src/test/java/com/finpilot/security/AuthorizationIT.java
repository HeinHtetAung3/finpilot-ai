package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;

/**
 * Role-based method security with real sessions (security-design §12.3 A-1/A-2 foundations). The probe controller
 * exists only in this test (nested classes of tests are excluded from component scanning) and is imported here.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CleanTestDatabaseConfig.class, AuthorizationIT.RoleProbeController.class})
class AuthorizationIT {

    private static final String CLERK_ACTION = "/api/v1/test-probes/clerk-action";
    private static final String APPROVER_ACTION = "/api/v1/test-probes/approver-action";
    private static final String BODY = "{\"note\":\"probe\"}";

    @LocalServerPort
    private int port;

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @Test
    void clerkMayDoClerkWorkButNotApprove() {
        DemoSession clerk = api.startDemo();

        assertThat(post(clerk, CLERK_ACTION).status()).isEqualTo(200);
        Response denied = post(clerk, APPROVER_ACTION);
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.jsonBody().get("code").asString()).isEqualTo("FORBIDDEN_ROLE");
    }

    @Test
    void approverMayApproveButNotDoClerkWork() {
        DemoSession approver = switchTo(api.startDemo(), "Approver");

        assertThat(post(approver, APPROVER_ACTION).status()).isEqualTo(200);
        assertThat(post(approver, CLERK_ACTION).status()).isEqualTo(403);
    }

    @Test
    void financeManagerHoldsBothRoles() {
        DemoSession manager = switchTo(api.startDemo(), "Finance Manager");

        assertThat(post(manager, CLERK_ACTION).status()).isEqualTo(200);
        assertThat(post(manager, APPROVER_ACTION).status()).isEqualTo(200);
    }

    @Test
    void smuggledWorkspaceIdInTheBodyIsRejected() {
        DemoSession clerk = api.startDemo();

        Response response = api.send("POST", CLERK_ACTION, clerk.token(), clerk.csrfToken(),
                "{\"note\":\"probe\",\"workspaceId\":\"00000000-0000-0000-0000-000000000000\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.jsonBody().get("code").asString()).isEqualTo("MALFORMED_REQUEST");
        assertThat(response.jsonBody().get("requestId").asString()).isNotBlank();
    }

    @Test
    void roleChecksStillRequireAValidSession() {
        assertThat(api.send("POST", CLERK_ACTION, null, null, BODY).status()).isIn(401, 403);
    }

    private Response post(DemoSession session, String path) {
        return api.send("POST", path, session.token(), session.csrfToken(), BODY);
    }

    private DemoSession switchTo(DemoSession session, String title) {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}");
        return new DemoSession(switched.sessionToken().orElseThrow(),
                switched.jsonBody().get("csrfToken").asString(), switched.jsonBody());
    }

    record ProbeRequest(String note) {
    }

    /** Test-only endpoints protected exactly like future business services. */
    @RestController
    @RequestMapping("/api/v1/test-probes")
    static class RoleProbeController {

        @PostMapping("/clerk-action")
        @PreAuthorize(Roles.AP_CLERK)
        Map<String, String> clerkAction(@AuthenticationPrincipal DemoPrincipal principal,
                @RequestBody ProbeRequest request) {
            return Map.of("done", "clerk");
        }

        @PostMapping("/approver-action")
        @PreAuthorize(Roles.APPROVER)
        Map<String, String> approverAction(@AuthenticationPrincipal DemoPrincipal principal,
                @RequestBody ProbeRequest request) {
            return Map.of("done", "approver");
        }
    }
}
