package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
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

import tools.jackson.databind.JsonNode;

/**
 * {@code GET /api/v1/ai/usage} (ui-design §12.6 D4) in the test setup: the demo reader stands in for document reading
 * (with its per-workspace quota), explanations and questions are answered by fixed rules (no quota). Only the
 * caller's own workspace counts.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class AiUsageIT {

    private static final String USAGE = "/api/v1/ai/usage";

    @LocalServerPort
    private int port;

    private DemoApiClient api;
    private DemoSession session;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
    }

    @Test
    void saysWhatAnswersAndWhatIsLeftWithoutCostOrBudget() {
        JsonNode usage = usage(session);

        assertThat(usage.toString()).isEqualTo("{\"documentReading\":{\"mode\":\"DEMO\",\"limit\":10,\"remaining\":10},"
                + "\"explanations\":{\"mode\":\"RULES\",\"limit\":null,\"remaining\":null},"
                + "\"assistant\":{\"mode\":\"RULES\",\"limit\":null,\"remaining\":null}}");
    }

    @Test
    void countsOnlyTheCallersOwnWorkspace() {
        DemoSession other = api.startDemo();
        for (int i = 0; i < 3; i++) {
            assertThat(read(other).status()).isEqualTo(201);
        }
        assertThat(read(session).status()).isEqualTo(201);

        assertThat(usage(session).get("documentReading").get("remaining").asInt()).isEqualTo(9);
        assertThat(usage(other).get("documentReading").get("remaining").asInt()).isEqualTo(7);
    }

    @Test
    void everyIdentityMayReadItButOnlyWithASession() {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle("Approver") + "\"}");
        DemoSession approver = DemoSession.from(switched);

        assertThat(api.send("GET", USAGE, approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("GET", USAGE, null, null, null).status()).isIn(401, 403);
    }

    private JsonNode usage(DemoSession who) {
        Response response = api.send("GET", USAGE, who.token(), null, null);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private Response read(DemoSession who) {
        return api.send("POST", "/api/v1/extractions/samples/docking-stations", who.token(), who.csrfToken(), null);
    }
}
