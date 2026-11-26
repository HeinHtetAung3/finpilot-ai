package com.finpilot.ai.provider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCountTokensParams;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;
import com.finpilot.ai.provider.ExtractionProvider.Usage;

/**
 * One bounded Claude call with a fixed JSON answer, shared by every AI feature.
 * <ul>
 *   <li><b>Bounded cost:</b> the request is measured first (token counting does not run the model) and refused above the
 *       input limit; the answer is capped. The client must not retry on its own, because a retry could be billed again.
 *       </li>
 *   <li><b>Nothing is logged</b> but the kind of failure: a provider's message could repeat what was sent.</li>
 * </ul>
 */
final class ClaudeMessages {

    static final String MODEL = "claude-haiku-5-5";

    private static final BigDecimal INPUT_USD_PER_MILLION = new BigDecimal("0.10");
    private static final BigDecimal OUTPUT_USD_PER_MILLION = new BigDecimal("0.50");
    private static final Logger log = LoggerFactory.getLogger(ClaudeMessages.class);

    private final AnthropicClient client;

    ClaudeMessages(AnthropicClient client) {
        this.client = client;
    }

    record Reply(String text, Usage usage) {
    }

    Reply ask(String instructions, List<ContentBlockParam> blocks, Map<String, Object> jsonSchema, int maxInputTokens,
            int maxOutputTokens) throws ProviderException {
        JsonOutputFormat.Schema.Builder schema = JsonOutputFormat.Schema.builder();
        jsonSchema.forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
        OutputConfig output = OutputConfig.builder()
                .effort(OutputConfig.Effort.LOW)
                .format(JsonOutputFormat.builder().schema(schema.build()).build())
                .build();
        Message message;
        try {
            long inputTokens = client.messages().countTokens(MessageCountTokensParams.builder()
                    .model(MODEL).system(instructions).outputConfig(output)
                    .addUserMessageOfContentBlockParams(blocks).build()).inputTokens();
            if (inputTokens > maxInputTokens) {
                throw new ProviderException(Reason.TOO_LONG, Usage.NONE, null);
            }
            message = client.messages().create(MessageCreateParams.builder()
                    .model(MODEL).maxTokens(maxOutputTokens).system(instructions).outputConfig(output)
                    .addUserMessageOfContentBlockParams(blocks).build());
        }
        catch (AnthropicServiceException ex) {
            log.warn("ai.claude.refused status={}", ex.statusCode());
            boolean request = (ex.statusCode() == 400 || ex.statusCode() == 413) && !spendingLimitReached(ex);
            // A rejected request is not billed; after a server error that is unknown, so the reservation stays.
            throw new ProviderException(request ? Reason.UNREADABLE : Reason.UNAVAILABLE,
                    ex.statusCode() < 500 ? Usage.NONE : null, null);
        }
        catch (AnthropicException ex) {
            log.warn("ai.claude.failed cause={}", ex.getClass().getSimpleName());
            throw new ProviderException(Reason.UNAVAILABLE, null, null);
        }
        return reply(message);
    }

    static BigDecimal cost(long inputTokens, long outputTokens) {
        return INPUT_USD_PER_MILLION.multiply(BigDecimal.valueOf(inputTokens))
                .add(OUTPUT_USD_PER_MILLION.multiply(BigDecimal.valueOf(outputTokens)))
                .divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.UP);
    }

    /** An object schema that allows exactly these properties, all required. */
    static Map<String, Object> object(Map<String, Object> properties, List<String> required) {
        return Map.of("type", "object", "properties", properties, "required", required,
                "additionalProperties", false);
    }

    /** A spending limit set in the Claude Console also answers 400; it says nothing about the request. */
    private static boolean spendingLimitReached(AnthropicServiceException ex) {
        return String.valueOf(ex.getMessage()).contains("API usage limits");
    }

    private static Reply reply(Message message) throws ProviderException {
        Usage usage = usage(message);
        StopReason stop = message.stopReason().orElse(null);
        if (StopReason.REFUSAL.equals(stop)) {
            throw new ProviderException(Reason.REFUSED, usage, null);
        }
        if (!StopReason.END_TURN.equals(stop)) {
            throw new ProviderException(Reason.TRUNCATED, usage, null);
        }
        // Thinking blocks may come first: take the text blocks, whatever their position.
        return new Reply(message.content().stream().flatMap(block -> block.text().stream()).map(t -> t.text())
                .collect(Collectors.joining()), usage);
    }

    /** Cache tokens are counted at the full input price: never below the real cost of a call without caching. */
    private static Usage usage(Message message) {
        long input = message.usage().inputTokens() + message.usage().cacheCreationInputTokens().orElse(0L)
                + message.usage().cacheReadInputTokens().orElse(0L);
        long output = message.usage().outputTokens();
        return new Usage(Math.clamp(input, 0, Integer.MAX_VALUE), Math.clamp(output, 0, Integer.MAX_VALUE),
                cost(input, output));
    }
}
