package com.finpilot.dashboard.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.dashboard.application.DashboardService;
import com.finpilot.security.DemoPrincipal;

/** Dashboard summary for every identity (docs/api-design.md §3.2). */
@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    /** The service's records are the response: plain read-model values, no entities. */
    @GetMapping("/summary")
    public DashboardService.Summary summary(@AuthenticationPrincipal DemoPrincipal principal) {
        return dashboard.summary(principal);
    }
}
