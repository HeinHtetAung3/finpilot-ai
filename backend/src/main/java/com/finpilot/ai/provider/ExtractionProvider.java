package com.finpilot.ai.provider;

import java.math.BigDecimal;

/**
 * Reads the fields of an invoice document. Business code depends only on this interface (BD-19); a provider is an
 * untrusted helper:
 * <ul>
 *   <li>it gets the bytes and the detected type and nothing else (no workspace, actor, filename or other data);</li>
 *   <li>its answer is JSON text that {@code ExtractionSchema} validates strictly before anything is stored;</li>
 *   <li>it has no access to business services, so it cannot create, match or approve anything.</li>
 * </ul>
 * Implementations must not log document contents, prompts or answers. The caller enforces the time limit by
 * interrupting the thread.
 */
public interface ExtractionProvider {

    /** Stable name stored with every reading, e.g. {@code demo}. */
    String name();

    /** Model identifier stored with every reading. */
    String model();

    /** True when the results are fixed examples rather than AI output; shown to the visitor. */
    boolean simulated();

    /** Worst-case cost of one call, reserved against the daily budget before the call. */
    BigDecimal maxCostUsd();

    Answer extract(byte[] content, String mediaType) throws ProviderException, InterruptedException;

    /** The provider's raw answer and what the call used. */
    record Answer(String json, Usage usage) {
    }

    record Usage(int inputTokens, int outputTokens, BigDecimal costUsd) {

        public static final Usage NONE = new Usage(0, 0, BigDecimal.ZERO);
    }

    /** Why a call produced no usable answer. The message is never shown or stored: it may come from the provider. */
    class ProviderException extends Exception {

        private static final long serialVersionUID = 1L;

        public enum Reason {
            /** The provider could not be reached, refused the credentials, or is overloaded. */
            UNAVAILABLE,
            /** The provider declined to process the document. */
            REFUSED,
            /** The answer was cut off before it was complete. */
            TRUNCATED,
            /** The document is too large to read within the reserved cost. */
            TOO_LONG,
            /** The provider rejected the document itself (damaged, password protected, unsupported). */
            UNREADABLE,
            /** Demo provider only: not one of the bundled samples. */
            NOT_A_SAMPLE
        }

        private final Reason reason;
        private final transient Usage usage;

        public ProviderException(Reason reason, Usage usage, Throwable cause) {
            super(reason.name(), cause);
            this.reason = reason;
            this.usage = usage;
        }

        public Reason reason() {
            return reason;
        }

        /** Tokens used (and paid) although there is no answer; {@code null} = unknown, so the reservation stays. */
        public Usage usage() {
            return usage;
        }
    }
}
