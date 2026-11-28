package com.finpilot.dashboard.api;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.dashboard.application.ReportService;
import com.finpilot.security.DemoPrincipal;

/** Reports & analytics for every identity (docs/api-design.md §3.13). Read-only; there is no export. */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    /** {@code from}/{@code to}: ISO dates, inclusive, optional; the invoice dates the report covers. */
    @GetMapping
    public ReportService.Report report(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return reports.report(principal, from, to);
    }
}
