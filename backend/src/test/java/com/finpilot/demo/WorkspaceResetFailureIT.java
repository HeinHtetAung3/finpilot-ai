package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;
import com.finpilot.support.isolation.WorkspaceStateDigest;

/**
 * A failure in the middle of a reset (after the new workspace and identities were written) must leave the visitor
 * exactly where they were: same workspace, same data, same working cookie and CSRF token, no orphaned new workspace.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CleanTestDatabaseConfig.class, WorkspaceResetFailureIT.SwitchableFailingSeeder.class})
class WorkspaceResetFailureIT {

    static final AtomicBoolean FAIL = new AtomicBoolean(false);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void stopFailing() {
        FAIL.set(false);
    }

    @Test
    void failedResetLeavesTheOldWorkspaceAndSessionUntouched() {
        DemoApiClient api = new DemoApiClient(port);
        DemoSession session = api.startDemo(); // seeding works normally here
        UUID workspace = TestSessions.workspaceOf(jdbc, session.token());
        Map<String, String> before = WorkspaceStateDigest.of(jdbc, workspace);
        int workspacesBefore = jdbc.queryForObject("SELECT count(*) FROM demo_workspaces", Integer.class);

        FAIL.set(true);
        Response reset = api.send("POST", "/api/v1/demo/workspace/reset", session.token(), session.csrfToken(),
                "{\"confirmation\":\"RESET\"}");

        assertThat(reset.status()).isEqualTo(500);
        assertThat(reset.setCookie()).as("no new cookie on failure").isEmpty();
        assertThat(WorkspaceStateDigest.of(jdbc, workspace)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM demo_workspaces", Integer.class))
                .as("no orphaned new workspace").isEqualTo(workspacesBefore);
        Response current = api.send("GET", "/api/v1/demo/session", session.token(), null, null);
        assertThat(current.status()).isEqualTo(200);
        assertThat(current.jsonBody().get("csrfToken").asString()).isEqualTo(session.csrfToken());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SwitchableFailingSeeder {

        @Bean
        WorkspaceSeeder switchableFailingSeeder() {
            return new WorkspaceSeeder() {
                @Override
                public int order() {
                    return 950;
                }

                @Override
                public String name() {
                    return "switchable-failure-for-test";
                }

                @Override
                public void seed(SeedContext context) {
                    if (FAIL.get()) {
                        throw new IllegalStateException("simulated failure during reset");
                    }
                }
            };
        }
    }
}
