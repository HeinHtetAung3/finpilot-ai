package com.finpilot.ai.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.ai.application.AssistantService;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The read-only finance assistant (docs/api-design.md §3.11) for every identity. A POST because it may use quota and
 * is audited; it changes no finance data.
 */
@RestController
@RequestMapping("/api/v1/assistant/questions")
public class AssistantController {

    private final AssistantService assistant;

    public AssistantController(AssistantService assistant) {
        this.assistant = assistant;
    }

    @PostMapping
    public AnswerResponse ask(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody QuestionRequest request) {
        AssistantService.View v = assistant.ask(principal, request.question());
        return new AnswerResponse(v.outcome(), v.answer(), v.sources().stream()
                .map(s -> new SourceResponse(s.entityType(), s.entityId(), s.label())).toList(), v.intent(),
                v.interpretedBy(), v.model(), v.fallback());
    }

    /** Plain text up to 500 characters; line breaks and tabs are allowed, other control characters are not. */
    public record QuestionRequest(
            @NotBlank @Size(max = AssistantService.MAX_QUESTION)
            @Pattern(regexp = "(?s)[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\p{Cf}]*",
                    message = "must not contain control characters") String question) {
    }

    public record SourceResponse(String entityType, UUID entityId, String label) {
    }

    public record AnswerResponse(String outcome, String answer, List<SourceResponse> sources, String intent,
            String interpretedBy, String model, String fallback) {
    }
}
