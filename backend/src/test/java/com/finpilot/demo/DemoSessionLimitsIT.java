package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.Response;

/**
 * Abuse controls on demo creation (security-design §12.2 S-8). Uses its own application context with tiny limits;
 * that context starts from a freshly cleaned test database, so the active-workspace count starts at zero.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "finpilot.demo.session-creation-limit-per-hour=3",
        "finpilot.demo.max-active-workspaces=2"})
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class DemoSessionLimitsIT {

    @LocalServerPort
    private int port;

    @Test
    void globalCapacityThenPerClientRateLimitAreEnforced() {
        DemoApiClient api = new DemoApiClient(port);

        assertThat(api.send("POST", "/api/v1/demo/sessions", null, null, null).status()).isEqualTo(201);
        assertThat(api.send("POST", "/api/v1/demo/sessions", null, null, null).status()).isEqualTo(201);

        Response full = api.send("POST", "/api/v1/demo/sessions", null, null, null);
        assertThat(full.status()).isEqualTo(503);
        assertThat(full.jsonBody().get("code").asString()).isEqualTo("DEMO_CAPACITY_REACHED");

        Response limited = api.send("POST", "/api/v1/demo/sessions", null, null, null);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.jsonBody().get("code").asString()).isEqualTo("RATE_LIMITED");
    }
}
