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
 * @param timeout                     hard limit for one provider call
 * @param maxConcurrent               provider calls running at the same time
 * @param maxExtractionsPerWorkspace  readings per demo workspace
 * @param maxExtractionsPerDay        readings of all workspaces per UTC day (a reset does not refund them)
 * @param dailyBudgetUsd              hard limit of estimated provider cost per UTC day
 */
@ConfigurationProperties("finpilot.ai")
public record AiProperties(
        @DefaultValue("demo") Provider extractionProvider,
        @DefaultValue("20s") Duration timeout,
        @DefaultValue("4") int maxConcurrent,
        @DefaultValue("10") int maxExtractionsPerWorkspace,
        @DefaultValue("300") int maxExtractionsPerDay,
        @DefaultValue("1.00") BigDecimal dailyBudgetUsd) {

    public enum Provider {
        DEMO, CLAUDE, NONE
    }

    public AiProperties {
        if (timeout.isNegative() || timeout.isZero() || maxConcurrent < 1 || maxExtractionsPerWorkspace < 0
                || maxExtractionsPerDay < 0 || dailyBudgetUsd.signum() < 0) {
            throw new IllegalStateException("finpilot.ai.* limits must not be negative; timeout and max-concurrent "
                    + "must be positive");
        }
    }
}
