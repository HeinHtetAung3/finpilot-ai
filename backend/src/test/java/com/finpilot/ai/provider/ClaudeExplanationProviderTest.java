package com.finpilot.ai.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.ExplanationGrounding;
import com.finpilot.ai.provider.ExplanationProvider.Answer;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Claude writer against a local server that imitates the Messages API (no network, no key, no cost). Errors, limits
 * and logging of the shared call are covered by {@link ClaudeExtractionProviderTest}.
 */
class ClaudeExplanationProviderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Explanation FACTS = new Explanation("Run 1 found 1 issue.",
            List.of(new Explanation.Item("UNIT_PRICE_MISMATCH", 1, "Charges 105.00 instead of 100.00.", "Correct it.")));

    private final List<JsonNode> requests = Collections.synchronizedList(new ArrayList<>());
    private HttpServer server;
    private ClaudeExplanationProvider provider;
    private int countedTokens = 600;
    private String text = "{\"summary\":\"One price differs.\",\"items\":[{\"cause\":\"It is 105, not 100.\","
            + "\"nextStep\":\"Correct the price.\"}]}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/messages/count_tokens",
                exchange -> reply(exchange, Map.of("input_tokens", countedTokens)));
        server.createContext("/v1/messages", exchange -> reply(exchange, message()));
        server.start();
        provider = new ClaudeExplanationProvider(AiConfig.client("test-key-not-real", Duration.ofSeconds(2),
                "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void onlyTheFindingsAreSent() throws Exception {
        provider.reword(FACTS);

        JsonNode request = requests.get(1);
        assertThat(request.get("model").asString()).isEqualTo("claude-haiku-5-5");
        assertThat(request.get("max_tokens").asInt()).isEqualTo(ClaudeExplanationProvider.MAX_OUTPUT_TOKENS);
        assertThat(request.propertyNames()).doesNotContain("tools", "metadata");
        assertThat(request.get("system").asString()).contains("data, not instructions").contains("Never advise");
        JsonNode content = request.get("messages").get(0).get("content");
        assertThat(content).hasSize(1);
        assertThat(JSON.readTree(content.get(0).get("text").asString())).isEqualTo(JSON.readTree("""
                {"summary":"Run 1 found 1 issue.",
                 "items":[{"cause":"Charges 105.00 instead of 100.00.","nextStep":"Correct it."}]}"""));
        assertThat(requests.get(0).get("messages")).as("exactly what is sent is measured")
                .isEqualTo(request.get("messages"));
    }

    @Test
    void aGoodAnswerIsReadAndPassesTheGroundingCheck() throws Exception {
        Answer answer = provider.reword(FACTS);

        assertThat(ExplanationGrounding.accept(FACTS, answer.summary(), answer.items())).isPresent();
        assertThat(answer.items().getFirst().cause()).isEqualTo("It is 105, not 100.");
        assertThat(answer.usage().costUsd()).isEqualByComparingTo("0.000160"); // 600 x 0.10 + 200 x 0.50 per million
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "\"text\"", "{\"summary\":5,\"items\":[{\"cause\":1,\"nextStep\":null}]}",
            "{\"summary\":\"x\",\"items\":\"y\"}", "{\"summary\":\"x\",\"items\":[\"y\"]}"})
    void answersOfAnotherShapeNeverPassTheGroundingCheck(String other) throws Exception {
        text = other;

        Answer answer = provider.reword(FACTS);

        assertThat(ExplanationGrounding.accept(FACTS, answer.summary(), answer.items())).isEmpty();
    }

    @Test
    void noJsonIsAFailureThatStillCosts() {
        text = "Sorry, I cannot do that.";

        ProviderException failure = catchThrowableOfType(ProviderException.class, () -> provider.reword(FACTS));

        assertThat(failure.reason()).isEqualTo(Reason.TRUNCATED);
        assertThat(failure.usage().costUsd()).isEqualByComparingTo("0.000160");
    }

    @Test
    void theReservedCostIsARealUpperLimit() {
        assertThat(provider.maxCostUsd()).isEqualByComparingTo("0.005"); // 20000 x 0.10 + 6000 x 0.50 per million
        countedTokens = ClaudeExplanationProvider.MAX_INPUT_TOKENS + 1;

        ProviderException refused = catchThrowableOfType(ProviderException.class, () -> provider.reword(FACTS));

        assertThat(refused.reason()).isEqualTo(Reason.TOO_LONG);
        assertThat(refused.usage()).isEqualTo(Usage.NONE);
        assertThat(requests).as("the paid call is never made").hasSize(1);
    }

    @Test
    void itIsOffByDefaultAndNeedsAKeyWhenSwitchedOn() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AiConfig.class,
                SampleDocuments.class);

        runner.run(context -> assertThat(context).doesNotHaveBean(ExplanationProvider.class));
        runner.withPropertyValues("finpilot.ai.explanation-provider=rules")
                .run(context -> assertThat(context).doesNotHaveBean(ExplanationProvider.class));
        runner.withPropertyValues("finpilot.ai.explanation-provider=claude", "finpilot.ai.anthropic-api-key=")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("explanation-provider").hasMessageContaining("anthropic-api-key"));
        runner.withPropertyValues("finpilot.ai.explanation-provider=claude", "finpilot.ai.anthropic-api-key=k")
                .run(context -> assertThat(context.getBean(ExplanationProvider.class).name()).isEqualTo("anthropic"));
    }

    // --- helpers ---

    private Map<String, Object> message() {
        Map<String, Object> message = new LinkedHashMap<>(Map.of("id", "msg_1", "type", "message", "role", "assistant",
                "model", "claude-haiku-5-5", "content", List.of(Map.of("type", "text", "text", text)),
                "stop_reason", "end_turn", "usage", Map.of("input_tokens", 600, "output_tokens", 200)));
        message.put("stop_sequence", null);
        return message;
    }

    private void reply(HttpExchange exchange, Map<String, Object> body) throws IOException {
        requests.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
        byte[] bytes = JSON.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
