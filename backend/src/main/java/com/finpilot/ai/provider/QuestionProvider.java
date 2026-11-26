package com.finpilot.ai.provider;

import java.math.BigDecimal;

import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.Usage;

/**
 * Understands a free-text question: which of the fixed question types it is, and the record it names. It gets only the
 * question, never workspace data, and its result is validated before any data is read.
 */
public interface QuestionProvider {

    String name();

    String model();

    /** Worst-case cost of one call, reserved against the daily budget before the call. */
    BigDecimal maxCostUsd();

    Answer interpret(String question) throws ProviderException, InterruptedException;

    /** {@code intent}: a name of {@code AssistantIntent}, unchecked. {@code reference}: as written, or empty. */
    record Answer(String intent, String reference, Usage usage) {
    }
}
