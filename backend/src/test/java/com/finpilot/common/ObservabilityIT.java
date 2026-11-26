package com.finpilot.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

/** Readiness covers the database and the document folder; every API request leaves one log line without its ids. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void readinessIsUpAndShowsNoDetails() {
        Response readiness = new DemoApiClient(port).send("GET", "/actuator/health/readiness", null, null, null);

        assertThat(readiness.status()).isEqualTo(200);
        assertThat(readiness.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void eachApiRequestLogsItsRouteStatusAndDurationButNotItsIds(CapturedOutput output) {
        DemoApiClient api = new DemoApiClient(port);
        DemoSession session = api.startDemo();
        String invoice = jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ?"
                + " AND reference = 'AP-000001'", String.class, TestSessions.workspaceOf(jdbc, session.token()));

        assertThat(api.send("GET", "/api/v1/invoices/" + invoice + "?x=secret-query", session.token(), null, null)
                .status()).isEqualTo(200);
        assertThat(api.send("GET", "/api/v1/invoices", null, null, null).status()).isEqualTo(401);
        api.send("GET", "/actuator/health", null, null, null);

        assertThat(output.getAll())
                .containsPattern("http\\.request method=GET route=/api/v1/invoices/\\{id} status=200 ms=\\d+")
                .contains("http.request method=GET route=- status=401")
                .doesNotContain(invoice)
                .doesNotContain("secret-query")
                .doesNotContain("route=/actuator");
    }
}
