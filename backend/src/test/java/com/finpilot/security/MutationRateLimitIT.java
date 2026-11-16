package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;

/**
 * Per-session cap on state-changing requests. The limit follows the session even though each identity switch
 * rotates the token, and reads are never limited.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "finpilot.demo.mutation-limit-per-minute=3")
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class MutationRateLimitIT {

    @LocalServerPort
    private int port;

    @Test
    void stateChangingRequestsAreLimitedPerSessionAcrossTokenRotation() {
        DemoApiClient api = new DemoApiClient(port);
        DemoSession session = api.startDemo();
        String[] targets = {"Approver", "Finance Manager", "AP Clerk"};

        for (String title : targets) {
            Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(),
                    session.csrfToken(), "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}");
            assertThat(switched.status()).as("switch to %s", title).isEqualTo(200);
            session = new DemoSession(switched.sessionToken().orElseThrow(),
                    switched.jsonBody().get("csrfToken").asString(), switched.jsonBody());
        }

        Response limited = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle("Approver") + "\"}");
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.jsonBody().get("code").asString()).isEqualTo("RATE_LIMITED");

        // Reads stay available, and another visitor is unaffected.
        assertThat(api.send("GET", "/api/v1/demo/session", session.token(), null, null).status()).isEqualTo(200);
        DemoSession other = api.startDemo();
        assertThat(api.send("PUT", "/api/v1/demo/session/actor", other.token(), other.csrfToken(),
                "{\"actorId\":\"" + other.actorIdWithTitle("Approver") + "\"}").status()).isEqualTo(200);
    }
}
