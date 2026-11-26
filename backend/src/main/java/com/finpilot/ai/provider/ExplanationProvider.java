package com.finpilot.ai.provider;

import java.math.BigDecimal;
import java.util.List;

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.ExplanationGrounding.Wording;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.Usage;

/**
 * Rewords an explanation in friendlier language. It gets only the finished, deterministic explanation (no business
 * records, no access to services) and its wording is shown only if {@code ExplanationGrounding} accepts it.
 */
public interface ExplanationProvider {

    String name();

    String model();

    /** Worst-case cost of one call, reserved against the daily budget before the call. */
    BigDecimal maxCostUsd();

    Answer reword(Explanation facts) throws ProviderException, InterruptedException;

    /** Whether the texts are any good is decided by {@code ExplanationGrounding}; {@code usage} null = unknown. */
    record Answer(String summary, List<Wording> items, Usage usage) {

        public Answer {
            items = List.copyOf(items); // refuses null and null items
        }
    }
}
