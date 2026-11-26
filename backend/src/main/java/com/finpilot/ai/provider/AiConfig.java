package com.finpilot.ai.provider;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.LogLevel;
import com.finpilot.config.AiProperties;

/** Chooses the extraction provider from configuration. Without one, extraction is off and manual entry is used. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    /** Fixed, so that nothing in the environment can send the key somewhere else. */
    static final String API_URL = "https://api.anthropic.com";

    @Bean
    @ConditionalOnProperty(prefix = "finpilot.ai", name = "extraction-provider", havingValue = "demo",
            matchIfMissing = true)
    ExtractionProvider demoExtractionProvider(SampleDocuments samples) {
        return new DemoExtractionProvider(samples);
    }

    /** The key is read here only and never becomes part of a properties record that could be printed. */
    @Bean
    @ConditionalOnProperty(prefix = "finpilot.ai", name = "extraction-provider", havingValue = "claude")
    ExtractionProvider claudeExtractionProvider(@Value("${finpilot.ai.anthropic-api-key:}") String apiKey,
            AiProperties properties) {
        return new ClaudeExtractionProvider(client(requireKey("extraction-provider", apiKey), properties.timeout(),
                API_URL));
    }

    /** Without it, explanations use the fixed wording only. */
    @Bean
    @ConditionalOnProperty(prefix = "finpilot.ai", name = "explanation-provider", havingValue = "claude")
    ExplanationProvider claudeExplanationProvider(@Value("${finpilot.ai.anthropic-api-key:}") String apiKey,
            AiProperties properties) {
        return new ClaudeExplanationProvider(client(requireKey("explanation-provider", apiKey), properties.timeout(),
                API_URL));
    }

    /** Without it, keyword rules understand assistant questions. */
    @Bean
    @ConditionalOnProperty(prefix = "finpilot.ai", name = "assistant-provider", havingValue = "claude")
    QuestionProvider claudeQuestionProvider(@Value("${finpilot.ai.anthropic-api-key:}") String apiKey,
            AiProperties properties) {
        return new ClaudeQuestionProvider(client(requireKey("assistant-provider", apiKey), properties.timeout(),
                API_URL));
    }

    private static String requireKey(String property, String apiKey) {
        if (apiKey.isBlank() || apiKey.startsWith("replace_me") || apiKey.equals("configure_later")) {
            throw new IllegalStateException("finpilot.ai." + property + "=claude needs "
                    + "finpilot.ai.anthropic-api-key (env ANTHROPIC_API_KEY)");
        }
        return apiKey.strip();
    }

    /**
     * No automatic retries (a retry could be billed again) and no request logging (bodies contain documents), whatever
     * the environment says.
     */
    static AnthropicClient client(String apiKey, Duration timeout, String baseUrl) {
        return AnthropicOkHttpClient.builder()
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .timeout(timeout)
                .maxRetries(0)
                .logLevel(LogLevel.OFF)
                .build();
    }
}
