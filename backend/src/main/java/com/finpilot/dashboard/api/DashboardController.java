package com.finpilot.dashboard.api;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.common.web.ApiException;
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
     * The service's records are the response: plain read-model values, no entities. {@code from} and {@code to}
     * (inclusive invoice dates) come together or not at all; without them the period is the last eight weeks.
     */
    @GetMapping("/summary")
    public DashboardService.Summary summary(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (from == null && to == null) {
            return dashboard.summary(principal);
        }
        if (from == null || to == null) {
            throw invalid("Give both from and to, or neither.");
        }
        if (to.isBefore(from)) {
            throw invalid("to must not be before from.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > DashboardService.MAX_PERIOD_DAYS) {
            throw invalid("The period may be at most " + DashboardService.MAX_PERIOD_DAYS + " days.");
        }
        return dashboard.summary(principal, new DashboardService.DateRange(from, to));
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER", detail);
    }
}
