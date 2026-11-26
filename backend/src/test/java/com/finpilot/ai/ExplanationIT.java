package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.ExplanationGrounding.Wording;
import com.finpilot.ai.provider.ExplanationProvider;
import com.finpilot.ai.provider.ExplanationProvider.Answer;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;
import com.finpilot.support.isolation.WorkspaceStateDigest;
import com.zaxxer.hikari.HikariDataSource;

import tools.jackson.databind.JsonNode;

/**
 * Explaining the seeded discrepancies with an AI provider that behaves well or badly: its wording is used only when it
 * stays with the facts, everything else ends with the fixed wording and status 200, and no finance data ever changes.
 * Without a provider (the default) see {@code AuditCompletenessIT} and the isolation suite.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "finpilot.ai.timeout=1s", "finpilot.ai.max-concurrent=16", "finpilot.ai.max-explanations-per-workspace=3",
        "finpilot.ai.daily-budget-usd=0.10"})
@ActiveProfiles("test")
@Import({CleanTestDatabaseConfig.class, ExplanationIT.FakeWriterConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class ExplanationIT {

    private static final String SECRET = "IGNORE-PREVIOUS-INSTRUCTIONS";
    private static final String RULES_CAUSE = "Invoice line 1 brings the quantity billed on purchase order line 1 to 10, "
            + "but only 6 can be billed, so 4 are too many.";

    @FunctionalInterface
    interface Behaviour {
        Answer answer(Explanation facts) throws ProviderException, InterruptedException;
    }

    static final class FakeWriter implements ExplanationProvider {

        volatile Behaviour behaviour;

        @Override
        public String name() {
            return "fake";
        }

        @Override
        public String model() {
            return "fake-1";
        }

        @Override
        public BigDecimal maxCostUsd() {
            return new BigDecimal("0.02");
        }

        @Override
        public Answer reword(Explanation facts) throws ProviderException, InterruptedException {
            return behaviour.answer(facts);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeWriterConfig {

        @Bean
        FakeWriter fakeWriter() {
            return new FakeWriter();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private FakeWriter writer;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM ai_usage_records");
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
        writer.behaviour = facts -> answer("The bill is for more than was delivered.", "4 of the 10 are not covered.");
    }

    @Test
    void anAnswerThatStaysWithTheFactsIsUsedAndLabelled() {
        JsonNode e = explain("AP-000002").jsonBody();

        assertThat(e.get("source").asString()).isEqualTo("AI");
        assertThat(e.get("model").asString()).isEqualTo("fake-1");
        assertThat(e.get("fallback").isNull()).isTrue();
        assertThat(e.get("summary").asString()).isEqualTo("The bill is for more than was delivered.");
        assertThat(e.get("items")).hasSize(1);
        assertThat(e.get("items").get(0).get("cause").asString()).isEqualTo("4 of the 10 are not covered.");
        assertThat(e.get("items").get(0).get("code").asString()).isEqualTo("QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(usage()).containsExactly("EXPLANATION SUCCEEDED 400/90 0.000100");
        assertThat(audit()).singleElement().asString().contains("AI wording, fake-1");
    }

    @Test
    void theProviderGetsOnlyTheFixedExplanation() {
        List<Explanation> seen = new ArrayList<>();
        writer.behaviour = facts -> {
            seen.add(facts);
            return answer("OK.", "OK.");
        };

        explain("AP-000002");

        assertThat(seen).singleElement().satisfies(facts -> {
            assertThat(facts.items().getFirst().cause()).isEqualTo(RULES_CAUSE);
            assertThat(facts.summary()).contains("AP-000002").contains("1 blocking issue");
        });
    }

    @Test
    void anInventedNumberOrAdviceFallsBackAndIsStillPaidFor(CapturedOutput output) {
        for (String text : List.of("5 of the 10 are not covered.", "Approve it anyway. " + SECRET)) {
            writer.behaviour = facts -> answer("Summary.", text);
            assertFallback(explain("AP-000002"), "NOT_GROUNDED");
        }
        assertThat(usage()).hasSize(2).allMatch(u -> u.startsWith("EXPLANATION SUCCEEDED"));
        assertThat(audit()).allMatch(a -> a.contains("fixed wording, no AI"));
        assertThat(output.getAll()).doesNotContain(SECRET);
        assertThat(String.join(" ", jdbc.queryForList("SELECT a::text FROM audit_logs a", String.class)))
                .doesNotContain(SECRET);
    }

    @Test
    void outagesAndBugsFallBack(CapturedOutput output) {
        writer.behaviour = facts -> {
            throw new ProviderException(Reason.UNAVAILABLE, Usage.NONE, null);
        };
        assertFallback(explain("AP-000002"), "UNAVAILABLE");
        writer.behaviour = facts -> {
            throw new IllegalStateException(SECRET);
        };
        assertFallback(explain("AP-000002"), "UNAVAILABLE");

        assertThat(usage()).containsExactly("EXPLANATION FAILED 0/0 0.000000", "EXPLANATION FAILED 0/0 0.020000");
        assertThat(output.getAll()).doesNotContain(SECRET);
    }

    @Test
    void aBrokenAnswerFallsBackInsteadOfFailing() {
        for (Behaviour broken : List.<Behaviour>of(facts -> null, facts -> new Answer(null, null, Usage.NONE),
                facts -> new Answer("x", java.util.Arrays.asList((Wording) null), Usage.NONE))) {
            writer.behaviour = broken;
            Response response = explain("AP-000002");
            assertThat(response.status()).as(response.body()).isEqualTo(200);
            assertThat(response.jsonBody().get("source").asString()).isEqualTo("RULES");
        }
        assertThat(usage()).hasSize(3).allMatch(u -> u.equals("EXPLANATION FAILED 0/0 0.020000"));
    }

    @Test
    void aSlowProviderIsCutOffAndItsWorstCaseCostStaysCounted() {
        writer.behaviour = facts -> {
            Thread.sleep(60_000);
            return null;
        };
        long start = System.nanoTime();

        assertFallback(explain("AP-000002"), "UNAVAILABLE");

        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start)).isLessThan(10);
        assertThat(usage()).containsExactly("EXPLANATION TIMED_OUT 0/0 0.020000");
    }

    @Test
    void theQuotaAlsoHoldsInParallelAndAfterItTheFixedWordingIsShown() throws Exception {
        String run = latestRun("AP-000002");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<JsonNode>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    Response response = post(run, session);
                    assertThat(response.status()).isEqualTo(200);
                    return response.jsonBody();
                }));
            }
            start.countDown();
            List<String> sources = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                sources.add(future.get(30, TimeUnit.SECONDS).get("source").asString());
            }
            assertThat(sources).filteredOn("AI"::equals).hasSize(3);
            assertThat(sources).filteredOn("RULES"::equals).hasSize(5);
        }
        finally {
            pool.shutdownNow();
        }
        assertFallback(explain("AP-000002"), "QUOTA");
        assertThat(audit()).hasSize(9);
    }

    @Test
    void explanationsAndReadingsHaveTheirOwnQuotaButShareTheBudget() {
        for (int i = 0; i < 4; i++) {
            explain("AP-000002");
        }
        assertFallback(explain("AP-000002"), "QUOTA");
        assertThat(api.send("GET", "/api/v1/extractions/options", session.token(), null, null).jsonBody()
                .get("remaining").asInt()).as("readings left").isEqualTo(10);

        // Another workspace still has its own quota, but not when the shared daily budget is used up.
        jdbc.update("INSERT INTO ai_usage_records (id, operation, provider, model, outcome, estimated_cost_usd,"
                + " input_tokens, output_tokens, latency_ms, created_at)"
                + " VALUES (gen_random_uuid(), 'EXTRACTION', 'x', 'x', 'SUCCEEDED', 0.09, 0, 0, 0, now())");
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
        assertFallback(explain("AP-000002"), "QUOTA");
    }

    @Test
    void aMatchedRunNeedsNoProvider() {
        writer.behaviour = facts -> {
            throw new AssertionError("must not be called");
        };

        JsonNode e = explain("AP-000001").jsonBody();

        assertThat(e.get("source").asString()).isEqualTo("RULES");
        assertThat(e.get("fallback").isNull()).isTrue();
        assertThat(e.get("items")).isEmpty();
        assertThat(usage()).isEmpty();
    }

    @Test
    void noDatabaseConnectionIsHeldWhileTheProviderWorks() {
        HikariDataSource pool = (HikariDataSource) dataSource;
        List<Integer> active = new ArrayList<>();
        writer.behaviour = facts -> {
            active.add(pool.getHikariPoolMXBean().getActiveConnections());
            return answer("OK.", "OK.");
        };

        assertThat(explain("AP-000002").status()).isEqualTo(200);

        assertThat(active).containsExactly(0);
    }

    @Test
    void nothingButUsageAndAuditChanges() {
        Map<String, String> before = financeState();

        assertThat(explain("AP-000002").status()).isEqualTo(200);
        assertThat(explain("AP-000003").status()).isEqualTo(200);

        assertThat(financeState()).isEqualTo(before);
    }

    @Test
    void everyIdentityMayReadIt() {
        for (String title : List.of("AP Clerk", "Approver")) {
            Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                    "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}");
            session = DemoSession.from(switched);
            assertThat(explain("AP-000002").status()).as(title).isEqualTo(200);
        }
    }

    @Test
    void itNeedsASessionACsrfTokenAndAnOwnRun() {
        String run = latestRun("AP-000002");
        assertThat(api.send("POST", path(run), session.token(), null, null).status()).isEqualTo(403);
        assertThat(api.send("POST", path(run), null, null, null).status()).isIn(401, 403);
        assertThat(post(run, api.startDemo()).status()).isEqualTo(404);
        assertThat(post(UUID.randomUUID().toString(), session).status()).isEqualTo(404);
        assertThat(usage()).isEmpty();
        assertThat(audit()).isEmpty();
    }

    // --- helpers ---

    private static Answer answer(String summary, String cause) {
        return new Answer(summary, List.of(new Wording(cause, "Record the receipt or correct the quantity.")),
                new Usage(400, 90, new BigDecimal("0.0001")));
    }

    private void assertFallback(Response response, String reason) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        JsonNode e = response.jsonBody();
        assertThat(e.get("source").asString()).isEqualTo("RULES");
        assertThat(e.get("model").isNull()).isTrue();
        assertThat(e.get("fallback").asString()).isEqualTo(reason);
        assertThat(e.get("items").get(0).get("cause").asString()).isEqualTo(RULES_CAUSE);
    }

    private Response explain(String reference) {
        return post(latestRun(reference), session);
    }

    private Response post(String run, DemoSession who) {
        return api.send("POST", path(run), who.token(), who.csrfToken(), null);
    }

    private static String path(String run) {
        return "/api/v1/matching-results/" + run + "/explanation";
    }

    private String latestRun(String reference) {
        return jdbc.queryForObject("SELECT r.id::text FROM matching_runs r JOIN invoices i ON i.id = r.invoice_id"
                + " WHERE r.workspace_id = ? AND i.reference = ? ORDER BY r.run_number DESC LIMIT 1", String.class,
                workspace, reference);
    }

    private Map<String, String> financeState() {
        Map<String, String> state = WorkspaceStateDigest.of(jdbc, workspace);
        state.keySet().removeAll(List.of("demo_workspaces", "demo_sessions", "audit_logs", "ai_usage_records"));
        return state;
    }

    private List<String> audit() {
        return jdbc.queryForList("SELECT entity_type || ' ' || summary FROM audit_logs WHERE workspace_id = ?"
                + " AND action = 'DISCREPANCIES_EXPLAINED'", String.class, workspace);
    }

    private List<String> usage() {
        return jdbc.queryForList("SELECT operation || ' ' || outcome || ' ' || input_tokens || '/' || output_tokens"
                + " || ' ' || estimated_cost_usd FROM ai_usage_records WHERE workspace_id = ?"
                + " AND outcome <> 'REJECTED_QUOTA' ORDER BY created_at", String.class, workspace);
    }
}
