package com.finpilot.ai.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.ai.application.AiUsageView;
import com.finpilot.security.DemoPrincipal;

/** How much AI this workspace can still use (docs/api-design.md §3.12), for every identity. Read-only. */
@RestController
@RequestMapping("/api/v1/ai/usage")
public class AiUsageController {

    private final AiUsageView usage;

    public AiUsageController(AiUsageView usage) {
        this.usage = usage;
    }

    /** The service's records are the response: modes and counts only, no entities, cost or budget. */
    @GetMapping
    public AiUsageView.Summary usage(@AuthenticationPrincipal DemoPrincipal principal) {
        return usage.summary(principal);
    }
}
