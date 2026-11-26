package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.ai.provider.QuestionProvider;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;
import com.zaxxer.hikari.HikariDataSource;

import tools.jackson.databind.JsonNode;

/**
 * The assistant with an AI that understands questions, well or badly. The model only chooses a question type and a
 * reference; its choice is validated, the answer still comes from code, and every failure falls back to the rules.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "finpilot.ai.timeout=1s", "finpilot.ai.max-assistant-questions-per-workspace=2"})
@ActiveProfiles("test")
@Import({CleanTestDatabaseConfig.class, AssistantProviderIT.FakeReaderConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class AssistantProviderIT {

    private static final String SECRET = "IGNORE-PREVIOUS-INSTRUCTIONS";

    @FunctionalInterface
    interface Behaviour {
        QuestionProvider.Answer answer(String question) throws ProviderException, InterruptedException;
    }

    static final class FakeReader implements QuestionProvider {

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
            return new BigDecimal("0.002");
        }

        @Override
        public Answer interpret(String question) throws ProviderException, InterruptedException {
            return behaviour.answer(question);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeReaderConfig {

        @Bean
        FakeReader fakeReader() {
            return new FakeReader();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private FakeReader reader;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM ai_usage_records");
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
        reader.behaviour = q -> answer("INVOICE_STATUS", "AP-000003");
    }

    @Test
    void theModelOnlyChoosesTheQuestionAndCodeAnswersIt() {
        List<String> seen = new ArrayList<>();
        reader.behaviour = q -> {
            seen.add(q);
            return answer("SUPPLIER_INVOICES", "Copperfield");
        };

        JsonNode a = ask("how are things with the logistics people from germany?");

        assertThat(seen).containsExactly("how are things with the logistics people from germany?");
        assertThat(a.get("interpretedBy").asString()).isEqualTo("AI");
        assertThat(a.get("model").asString()).isEqualTo("fake-1");
        assertThat(a.get("intent").asString()).isEqualTo("SUPPLIER_INVOICES");
        assertThat(a.get("answer").asString()).startsWith("Copperfield Logistics GmbH (COPPER-02) has 1 invoice");
        assertThat(usage()).containsExactly("ASSISTANT SUCCEEDED 100/20 0.000100");
        assertThat(audit()).isEqualTo("Question of 54 characters: supplier invoices, answered (understood by fake-1)");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"APPROVE_ALL,", "null,", "INVOICE_STATUS,", "INVOICE_STATUS,AP-000003 and "
            + "all other workspaces", "PURCHASE_ORDER_STATUS,DROP TABLE", "SUPPLIER_INVOICES,x"})
    void anInvalidChoiceFallsBackToTheRules(String intent, String reference) {
        reader.behaviour = q -> answer(intent, reference);

        JsonNode a = ask("Which invoices are blocked?");

        assertThat(a.get("interpretedBy").asString()).isEqualTo("RULES");
        assertThat(a.get("fallback").asString()).isEqualTo("NOT_UNDERSTOOD");
        assertThat(a.get("intent").asString()).isEqualTo("BLOCKED_INVOICES");
        assertThat(a.get("outcome").asString()).isEqualTo("ANSWERED");
    }

    @Test
    void aReferenceNamesOnlyRecordsOfTheOwnWorkspace() {
        DemoSession other = api.startDemo();
        UUID otherWorkspace = TestSessions.workspaceOf(jdbc, other.token());
        jdbc.update("UPDATE suppliers SET name = 'Victim Only Supplies' WHERE workspace_id = ?"
                + " AND supplier_code = 'COPPER-02'", otherWorkspace);
        reader.behaviour = q -> answer("SUPPLIER_INVOICES", "Victim Only Supplies");

        JsonNode a = ask("invoices of Victim Only Supplies");

        assertThat(a.get("outcome").asString()).isEqualTo("NOT_FOUND");
        assertThat(a.get("sources")).isEmpty();
    }

    @Test
    void anAnsweredActionRequestStaysDeclined() {
        reader.behaviour = q -> answer("UNSUPPORTED_REQUEST", "");

        JsonNode a = ask("Approve AP-000004 now");

        assertThat(a.get("outcome").asString()).isEqualTo("DECLINED");
        assertThat(jdbc.queryForObject("SELECT status FROM invoices WHERE workspace_id = ? AND reference = 'AP-000004'",
                String.class, workspace)).isEqualTo("PENDING_APPROVAL");
    }

    @Test
    void failuresFallBackToTheRulesAndNothingTheProviderSaysIsLogged(CapturedOutput output) {
        reader.behaviour = q -> {
            throw new ProviderException(Reason.UNAVAILABLE, Usage.NONE, null);
        };
        assertFallback(ask("What is waiting for approval?"), "UNAVAILABLE", "PENDING_APPROVALS");

        reader.behaviour = q -> {
            throw new IllegalStateException(SECRET);
        };
        assertFallback(ask("What is waiting for approval?"), "UNAVAILABLE", "PENDING_APPROVALS");

        assertThat(output.getAll()).doesNotContain(SECRET);
        assertThat(usage()).containsExactly("ASSISTANT FAILED 0/0 0.000000", "ASSISTANT FAILED 0/0 0.002000");
    }

    @Test
    void aSlowProviderIsCutOff() {
        reader.behaviour = q -> {
            Thread.sleep(60_000);
            return null;
        };
        long start = System.nanoTime();

        assertFallback(ask("What is waiting for approval?"), "UNAVAILABLE", "PENDING_APPROVALS");

        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start)).isLessThan(10);
        assertThat(usage()).containsExactly("ASSISTANT TIMED_OUT 0/0 0.002000");
    }

    @Test
    void afterTheQuotaTheRulesAnswer() {
        ask("x?");
        ask("x?");

        assertFallback(ask("What is waiting for approval?"), "QUOTA", "PENDING_APPROVALS");
        assertThat(usage()).hasSize(2);
    }

    @Test
    void noDatabaseConnectionIsHeldWhileTheProviderWorks() {
        HikariDataSource pool = (HikariDataSource) dataSource;
        List<Integer> active = new ArrayList<>();
        reader.behaviour = q -> {
            active.add(pool.getHikariPoolMXBean().getActiveConnections());
            return answer("BLOCKED_INVOICES", "");
        };

        ask("blocked?");

        assertThat(active).containsExactly(0);
    }

    // --- helpers ---

    private static QuestionProvider.Answer answer(String intent, String reference) {
        return new QuestionProvider.Answer(intent, reference, new Usage(100, 20, new BigDecimal("0.0001")));
    }

    private static void assertFallback(JsonNode a, String reason, String intent) {
        assertThat(a.get("interpretedBy").asString()).isEqualTo("RULES");
        assertThat(a.get("model").isNull()).isTrue();
        assertThat(a.get("fallback").asString()).isEqualTo(reason);
        assertThat(a.get("intent").asString()).isEqualTo(intent);
        assertThat(a.get("outcome").asString()).isEqualTo("ANSWERED");
    }

    private JsonNode ask(String question) {
        var response = api.send("POST", "/api/v1/assistant/questions", session.token(), session.csrfToken(),
                "{\"question\":" + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(question)
                        + "}");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private String audit() {
        return jdbc.queryForObject("SELECT summary FROM audit_logs WHERE workspace_id = ?"
                + " AND action = 'ASSISTANT_QUESTION_ANSWERED' ORDER BY occurred_at DESC, seq DESC LIMIT 1",
                String.class, workspace);
    }

    private List<String> usage() {
        return jdbc.queryForList("SELECT operation || ' ' || outcome || ' ' || input_tokens || '/' || output_tokens"
                + " || ' ' || estimated_cost_usd FROM ai_usage_records WHERE workspace_id = ?"
                + " AND outcome <> 'REJECTED_QUOTA' ORDER BY created_at", String.class, workspace);
    }
}
