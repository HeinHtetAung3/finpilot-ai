package com.finpilot.demo.seed;

import static org.assertj.core.api.Assertions.assertThat;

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

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.isolation.WorkspaceStateDigest;

/**
 * A seeder that fails <b>after</b> identities were written must roll back the entire demo start: no workspace, no
 * identities, no session, no audit row — and the visitor gets a generic error, not internals.
 * Uses its own context (with the failing seeder) that starts from a freshly cleaned test database.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CleanTestDatabaseConfig.class, WorkspaceSeedFailureIT.FailingSeederConfig.class})
class WorkspaceSeedFailureIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void seederFailureLeavesNoTrace() {
        Response response = new DemoApiClient(port).send("POST", "/api/v1/demo/sessions", null, null, null);

        assertThat(response.status()).isEqualTo(500);
        assertThat(response.jsonBody().get("code").asString()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.body()).doesNotContain("simulated seed failure");
        assertThat(response.setCookie()).isEmpty();

        assertThat(count("demo_workspaces")).isZero();
        for (String table : WorkspaceStateDigest.workspaceOwnedTables(jdbc)) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM \"" + table + "\"", Integer.class);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingSeederConfig {

        /** Runs after the identity seeder, so identities are already written when it fails. */
        @Bean
        WorkspaceSeeder failingSeeder() {
            return new WorkspaceSeeder() {
                @Override
                public int order() {
                    return 900;
                }

                @Override
                public String name() {
                    return "failing-for-test";
                }

                @Override
                public void seed(SeedContext context) {
                    context.require(SeededIdentities.class); // proves identities were seeded first
                    throw new IllegalStateException("simulated seed failure");
                }
            };
        }
    }
}
