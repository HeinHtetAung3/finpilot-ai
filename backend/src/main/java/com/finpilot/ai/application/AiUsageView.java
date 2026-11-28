package com.finpilot.ai.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.ai.provider.ExplanationProvider;
import com.finpilot.ai.provider.ExtractionProvider;
import com.finpilot.ai.provider.QuestionProvider;
import com.finpilot.security.DemoPrincipal;

/**
 * What the AI features of this workspace can still do (ui-design §12.6 D4), for display only: the reservation in
 * {@link AiUsage} is what enforces the limits. Only the caller's own workspace is counted; no budget, cost or daily
 * figures are shown.
 *
 * <p>Modes: {@code AI} when a provider is configured; for document reading {@code DEMO} when the demo reader stands in
 * (it uses the same per-workspace quota) and {@code OFF} when there is no reader; for explanations and questions
 * {@code RULES} when fixed rules answer, which uses no quota, so there is no limit to show.
 */
@Service
public class AiUsageView {

    public enum Mode {
        AI, DEMO, RULES, OFF
    }

    /** {@code limit} and {@code remaining} are null when no quota applies. */
    public record Feature(Mode mode, Integer limit, Integer remaining) {
    }

    public record Summary(Feature documentReading, Feature explanations, Feature assistant) {
    }

    private final AiUsage usage;
    private final Optional<ExtractionProvider> reader;
    private final boolean explanationAi;
    private final boolean questionAi;

    public AiUsageView(AiUsage usage, ObjectProvider<ExtractionProvider> reader,
            ObjectProvider<ExplanationProvider> writer, ObjectProvider<QuestionProvider> questions) {
        this.usage = usage;
        this.reader = Optional.ofNullable(reader.getIfAvailable());
        this.explanationAi = writer.getIfAvailable() != null;
        this.questionAi = questions.getIfAvailable() != null;
    }

    @Transactional(readOnly = true)
    public Summary summary(DemoPrincipal principal) {
        UUID workspace = principal.workspaceId();
        Feature reading = reader
                .map(r -> counted(r.simulated() ? Mode.DEMO : Mode.AI, AiUsage.Operation.EXTRACTION, workspace))
                .orElse(new Feature(Mode.OFF, null, null));
        return new Summary(reading,
                explanationAi ? counted(Mode.AI, AiUsage.Operation.EXPLANATION, workspace)
                        : new Feature(Mode.RULES, null, null),
                questionAi ? counted(Mode.AI, AiUsage.Operation.ASSISTANT, workspace)
                        : new Feature(Mode.RULES, null, null));
    }

    private Feature counted(Mode mode, AiUsage.Operation operation, UUID workspace) {
        return new Feature(mode, usage.workspaceLimit(operation), usage.remaining(operation, workspace));
    }
}
