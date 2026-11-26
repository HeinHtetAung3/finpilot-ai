package com.finpilot.config;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI settings ({@code finpilot.ai.*}), docs/security-design.md §13. No credentials here: a provider that needs a key
 * reads it from its own environment variable.
 *
 * @param extractionProvider          which {@code ExtractionProvider} to use
 * @param explanationProvider         who words explanations of discrepancies
 * @param timeout                     hard limit for one provider call
 * @param maxConcurrent               provider calls running at the same time
 * @param maxExtractionsPerWorkspace  readings per demo workspace
 * @param maxExtractionsPerDay        readings of all workspaces per UTC day (a reset does not refund them)
 * @param maxExplanationsPerWorkspace AI-worded explanations per demo workspace (the fixed wording is unlimited)
 * @param maxExplanationsPerDay       AI-worded explanations of all workspaces per UTC day
 * @param assistantProvider           who understands assistant questions (the answers always come from code)
 * @param maxAssistantQuestionsPerWorkspace questions understood by AI per demo workspace (rules are unlimited)
 * @param maxAssistantQuestionsPerDay questions understood by AI in all workspaces per UTC day
 * @param dailyBudgetUsd              hard limit of estimated provider cost per UTC day
 */
@ConfigurationProperties("finpilot.ai")
public record AiProperties(
        @DefaultValue("demo") Provider extractionProvider,
        @DefaultValue("rules") Wording explanationProvider,
        @DefaultValue("rules") Wording assistantProvider,
        @DefaultValue("20s") Duration timeout,
        @DefaultValue("4") int maxConcurrent,
        @DefaultValue("10") int maxExtractionsPerWorkspace,
        @DefaultValue("300") int maxExtractionsPerDay,
        @DefaultValue("20") int maxExplanationsPerWorkspace,
        @DefaultValue("500") int maxExplanationsPerDay,
        @DefaultValue("30") int maxAssistantQuestionsPerWorkspace,
        @DefaultValue("500") int maxAssistantQuestionsPerDay,
        @DefaultValue("1.00") BigDecimal dailyBudgetUsd) {

    public enum Provider {
        DEMO, CLAUDE, NONE
    }

    /** RULES: fixed rules only, no AI. CLAUDE: Claude may help, checked by code. */
    public enum Wording {
        RULES, CLAUDE
    }

    public AiProperties {
        if (timeout.isNegative() || timeout.isZero() || maxConcurrent < 1 || maxExtractionsPerWorkspace < 0
                || maxExtractionsPerDay < 0 || maxExplanationsPerWorkspace < 0 || maxExplanationsPerDay < 0
                || maxAssistantQuestionsPerWorkspace < 0 || maxAssistantQuestionsPerDay < 0
                || dailyBudgetUsd.signum() < 0) {
            throw new IllegalStateException("finpilot.ai.* limits must not be negative; timeout and max-concurrent "
                    + "must be positive");
        }
    }
}
