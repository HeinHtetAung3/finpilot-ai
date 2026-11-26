package com.finpilot.ai.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.ai.application.ExplanationService;
import com.finpilot.security.DemoPrincipal;

/**
 * Plain-language explanation of a matching run (docs/api-design.md §3.11) for every identity. A POST because it may use
 * quota and is audited; it changes no finance data.
 */
@RestController
@RequestMapping("/api/v1/matching-results/{id}/explanation")
public class ExplanationController {

    private final ExplanationService explanations;

    public ExplanationController(ExplanationService explanations) {
        this.explanations = explanations;
    }

    @PostMapping
    public ExplanationResponse explain(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        ExplanationService.View v = explanations.explain(principal, id);
        return new ExplanationResponse(v.matchingRunId(), v.source(), v.model(), v.fallback(),
                v.explanation().summary(), v.explanation().items().stream().map(i -> new ItemResponse(i.code(),
                        i.invoiceLine(), i.cause(), i.nextStep())).toList());
    }

    public record ItemResponse(String code, Integer invoiceLine, String cause, String nextStep) {
    }

    /** {@code source}: RULES (fixed wording, no AI) or AI. {@code fallback}: why AI wording was not used, if it was tried. */
    public record ExplanationResponse(UUID matchingResultId, String source, String model, String fallback,
            String summary, List<ItemResponse> items) {
    }
}
