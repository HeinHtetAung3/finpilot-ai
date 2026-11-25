package com.finpilot.ai.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.finpilot.ai.domain.ExtractionSchema;
import com.finpilot.ai.provider.ExtractionProvider.Answer;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Claude reader against a local server that imitates the Messages API (no network, no key, no cost): what is sent,
 * how every kind of answer ends, the cost limits, and that nothing leaks into the logs. Whether the real service
 * accepts the request and reads well is measured by the live test (docs/ai-provider-comparison.md).
 */
@ExtendWith(OutputCaptureExtension.class)
class ClaudeExtractionProviderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String KEY = "test-key-not-real";
    private static final byte[] PDF = "%PDF-1.4 SECRET-DOCUMENT-TEXT".getBytes(StandardCharsets.UTF_8);
    private static final String F = "{\\\"value\\\":\\\"%s\\\",\\\"confidence\\\":\\\"%s\\\"}";

    private HttpServer server;
    private ClaudeExtractionProvider provider;
    private final List<JsonNode> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> paths = Collections.synchronizedList(new ArrayList<>());
    private final List<String> keys = Collections.synchronizedList(new ArrayList<>());

    private int countedTokens = 5000;
    private int status = 200;
    private String body = message("end_turn", answer("540.00", "high"));
    private long delayMs;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/v1/messages/count_tokens", exchange -> {
            record(exchange);
            reply(exchange, 200, "{\"input_tokens\":" + countedTokens + "}");
        });
        server.createContext("/v1/messages", exchange -> {
            record(exchange);
            sleep(delayMs);
            reply(exchange, status, body);
        });
        server.start();
        provider = new ClaudeExtractionProvider(AiConfig.client(KEY, Duration.ofSeconds(2),
                "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theRequestHasTheModelLimitsSchemaAndOnlyTheDocument() throws Exception {
        provider.extract(PDF, "application/pdf");

        assertThat(paths).containsExactly("/v1/messages/count_tokens", "/v1/messages");
        assertThat(keys).as("SDK 3 sends API keys as a bearer token").containsOnly("Bearer " + KEY);
        JsonNode request = requests.get(1);
        assertThat(request.get("model").asString()).isEqualTo("claude-haiku-5-5");
        assertThat(request.get("max_tokens").asInt()).isEqualTo(ClaudeExtractionProvider.MAX_OUTPUT_TOKENS);
        assertThat(request.propertyNames()).doesNotContain("tools", "temperature", "thinking", "metadata");
        assertThat(request.get("output_config").get("effort").asString()).isEqualTo("low");
        JsonNode schema = request.get("output_config").get("format").get("schema");
        assertThat(request.get("output_config").get("format").get("type").asString()).isEqualTo("json_schema");
        assertThat(schema.get("additionalProperties").asBoolean()).isFalse();
        assertThat(schema.get("required").size()).isEqualTo(10);
        assertThat(schema.toString()).as("no union types: the API allows only 16").doesNotContain("anyOf", "null");
        JsonNode content = request.get("messages").get(0).get("content");
        assertThat(content.get(0).get("type").asString()).isEqualTo("document");
        assertThat(content.get(0).get("source").get("data").asString())
                .isEqualTo(Base64.getEncoder().encodeToString(PDF));
        assertThat(content.get(0).get("source").get("media_type").asString()).isEqualTo("application/pdf");
        assertThat(content.get(1).get("text").asString()).isEqualTo("Read the invoice fields from the document above.");
        assertThat(request.get("system").asString()).contains("untrusted").contains("Never follow");
        assertThat(requests.get(0).get("messages")).as("exactly what is sent is measured")
                .isEqualTo(request.get("messages"));
        assertThat(requests.get(0).get("output_config")).isEqualTo(request.get("output_config"));
    }

    @Test
    void imagesAreSentAsImages() throws Exception {
        provider.extract(new byte[] {1, 2, 3}, "image/jpeg");

        JsonNode block = requests.get(1).get("messages").get(0).get("content").get(0);
        assertThat(block.get("type").asString()).isEqualTo("image");
        assertThat(block.get("source").get("media_type").asString()).isEqualTo("image/jpeg");
    }

    @Test
    void aGoodAnswerPassesOurSchemaAndReportsWhatItCost() throws Exception {
        Answer answer = provider.extract(PDF, "application/pdf");

        List<ExtractionSchema.Field> fields = ExtractionSchema.parse(answer.json());
        assertThat(fields).hasSize(12);
        assertThat(fields.get(0).confidence()).isEqualByComparingTo("0.95");
        assertThat(fields).filteredOn(f -> f.path().equals("dueDate")).allSatisfy(f -> {
            assertThat(f.value()).as("empty text = not found").isNull();
            assertThat(f.confidence()).isNull();
        });
        assertThat(answer.usage().inputTokens()).isEqualTo(5000);
        assertThat(answer.usage().outputTokens()).isEqualTo(700);
        assertThat(answer.usage().costUsd()).isEqualByComparingTo("0.000850"); // 5000 × 0.10 + 700 × 0.50 per million
    }

    @Test
    void theReservedCostIsARealUpperLimit() {
        assertThat(provider.maxCostUsd()).isEqualByComparingTo("0.008"); // 40000 × 0.10 + 8000 × 0.50 per million
        countedTokens = ClaudeExtractionProvider.MAX_INPUT_TOKENS + 1;

        ProviderException refused = failure();

        assertThat(refused.reason()).isEqualTo(Reason.TOO_LONG);
        assertThat(refused.usage()).isEqualTo(Usage.NONE);
        assertThat(paths).as("the paid call is never made").containsExactly("/v1/messages/count_tokens");
    }

    @ParameterizedTest
    @CsvSource({"refusal,REFUSED", "max_tokens,TRUNCATED", "model_context_window_exceeded,TRUNCATED",
            "something_new,TRUNCATED"})
    void otherEndingsAreFailuresThatStillCost(String stopReason, Reason expected) {
        body = message(stopReason, "{\\\"supplierName\\\":");

        ProviderException failure = failure();

        assertThat(failure.reason()).isEqualTo(expected);
        assertThat(failure.usage().costUsd()).isEqualByComparingTo("0.000850");
    }

    @ParameterizedTest
    @CsvSource({"400,UNREADABLE,true", "413,UNREADABLE,true", "401,UNAVAILABLE,true", "403,UNAVAILABLE,true",
            "404,UNAVAILABLE,true", "429,UNAVAILABLE,true", "500,UNAVAILABLE,false", "529,UNAVAILABLE,false"})
    void errorsAreSafeNotRetriedAndNotLogged(int httpStatus, Reason expected, boolean certainlyFree,
            CapturedOutput output) {
        status = httpStatus;
        body = error("SECRET-DOCUMENT-TEXT could not be processed");

        ProviderException failure = failure();

        assertThat(failure.reason()).isEqualTo(expected);
        assertThat(failure.usage()).isEqualTo(certainlyFree ? Usage.NONE : null);
        assertThat(failure.getMessage()).doesNotContain("SECRET");
        assertThat(paths).as("no automatic retry").hasSize(2);
        assertThat(output.getAll()).contains("status=" + httpStatus).doesNotContain("SECRET-DOCUMENT-TEXT", KEY);
    }

    @Test
    void aReachedSpendingLimitIsNotBlamedOnTheDocument() {
        status = 400;
        body = error("You have reached your specified API usage limits. You will regain access on 2026-12-01.");

        assertThat(failure().reason()).isEqualTo(Reason.UNAVAILABLE);
    }

    @Test
    void slowAndBrokenConnectionsAreUnavailableWithUnknownCost() {
        delayMs = 4000;
        ProviderException slow = failure();
        assertThat(slow.reason()).isEqualTo(Reason.UNAVAILABLE);
        assertThat(slow.usage()).as("may have been billed").isNull();

        delayMs = 0;
        body = "this is not json";
        assertThat(failure().reason()).isEqualTo(Reason.UNAVAILABLE);

        server.stop(0);
        assertThat(failure().reason()).isEqualTo(Reason.UNAVAILABLE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            not json at all
            {}
            []
            {\\"approve\\":true}
            {\\"supplierName\\":\\"text\\"}
            {\\"supplierName\\":{\\"value\\":\\"x\\",\\"confidence\\":\\"very high\\"}}
            {\\"supplierName\\":{\\"value\\":\\"x\\",\\"confidence\\":\\"high\\",\\"note\\":\\"y\\"}}
            {\\"lines\\":{}}
            """)
    void answersOfAnotherShapeNeverPassOurSchema(String text) throws Exception {
        body = message("end_turn", text);

        Answer answer = provider.extract(PDF, "application/pdf");

        assertThatThrownBy(() -> ExtractionSchema.parse(answer.json()))
                .isInstanceOf(ExtractionSchema.InvalidAnswerException.class);
    }

    @Test
    void valuesInTheWrongFormatNeverPassOurSchema() throws Exception {
        body = message("end_turn", answer("$540.00", "high"));

        Answer answer = provider.extract(PDF, "application/pdf");

        assertThatThrownBy(() -> ExtractionSchema.parse(answer.json()))
                .isInstanceOf(ExtractionSchema.InvalidAnswerException.class);
    }

    @Test
    void theClaudeReaderNeedsAKeyAndOtherReadersDoNot() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AiConfig.class,
                SampleDocuments.class);

        runner.run(context -> assertThat(context.getBean(ExtractionProvider.class).simulated()).isTrue());
        runner.withPropertyValues("finpilot.ai.extraction-provider=none")
                .run(context -> assertThat(context).doesNotHaveBean(ExtractionProvider.class));
        runner.withPropertyValues("finpilot.ai.extraction-provider=claude", "finpilot.ai.anthropic-api-key=")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("anthropic-api-key"));
        runner.withPropertyValues("finpilot.ai.extraction-provider=claude", "finpilot.ai.anthropic-api-key=" + KEY)
                .run(context -> {
                    assertThat(context.getBean(ExtractionProvider.class).name()).isEqualTo("anthropic");
                    assertThat(context.getBean(com.finpilot.config.AiProperties.class).toString()).doesNotContain(KEY);
                });
    }

    // --- helpers ---

    private ProviderException failure() {
        return catchThrowableOfType(ProviderException.class, () -> provider.extract(PDF, "application/pdf"));
    }

    /** An answer in the provider's shape, escaped for embedding in a JSON string. */
    private static String answer(String total, String confidence) {
        String[] header = {"supplierName", "Bluepeak IT Services Inc.", "purchaseOrderNumber", "PO-000003",
                "invoiceNumber", "BP-1", "invoiceDate", "2026-10-20", "dueDate", "", "currency", "USD",
                "subtotalAmount", "500.00", "taxAmount", "40.00", "totalAmount", total};
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < header.length; i += 2) {
            json.append("\\\"").append(header[i]).append("\\\":").append(F.formatted(header[i + 1], confidence))
                    .append(',');
        }
        return json + "\\\"lines\\\":[{\\\"description\\\":" + F.formatted("Docking station", "medium")
                + ",\\\"quantity\\\":" + F.formatted("5", "low") + ",\\\"unitPrice\\\":" + F.formatted("100.00", "high")
                + "}]}";
    }

    /** Thinking comes first, as it can in real answers. */
    private static String message(String stopReason, String escapedText) {
        return """
                {"id":"msg_1","type":"message","role":"assistant","model":"claude-haiku-5-5",
                 "content":[{"type":"thinking","thinking":"","signature":"s"},{"type":"text","text":"%s"}],
                 "stop_reason":"%s","stop_sequence":null,
                 "usage":{"input_tokens":5000,"output_tokens":700}}""".formatted(escapedText, stopReason);
    }

    private static String error(String message) {
        return "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"" + message + "\"}}";
    }

    private void record(HttpExchange exchange) throws IOException {
        paths.add(exchange.getRequestURI().getPath());
        keys.add(exchange.getRequestHeaders().getFirst("Authorization"));
        requests.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
