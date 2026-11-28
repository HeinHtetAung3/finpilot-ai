package com.finpilot.dashboard.api;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    /**
     * The service's records are the response: plain read-model values, no entities. {@code from}/{@code to} (ISO
     * dates, inclusive, optional) choose the period of the invoice-date figures; status counts are always current.
     */
    @GetMapping("/summary")
    public DashboardService.Summary summary(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return dashboard.summary(principal, from, to);
    }
}
