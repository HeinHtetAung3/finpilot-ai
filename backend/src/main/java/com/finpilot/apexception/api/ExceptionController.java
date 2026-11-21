package com.finpilot.apexception.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.apexception.application.ExceptionService;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Exception endpoints (docs/api-design.md §3.8). There is no resolve endpoint (WF-41): exceptions clear when the data
 * is corrected and matching runs again.
 */
@RestController
@RequestMapping("/api/v1/exceptions")
public class ExceptionController {

    private static final Map<String, String> SORTABLE = Map.of("openedAt", "openedAt", "code", "code");

    private final ExceptionService exceptions;

    public ExceptionController(ExceptionService exceptions) {
        this.exceptions = exceptions;
    }

    /** Work queue; {@code status} defaults to OPEN, {@code status=ALL} shows resolved ones too. */
    @GetMapping
    public PageResponse<ExceptionSummaryResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false, defaultValue = "OPEN") String status,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        String statusFilter = ExceptionService.requireOneOf("status", status, Set.of("OPEN", "RESOLVED", "ALL"));
        Pageable pageable = PageRequests.of(page, size, sort, SORTABLE, Sort.by(Sort.Order.desc("openedAt")), "id");
        return PageResponse.from(exceptions.list(principal, "ALL".equals(statusFilter) ? null : statusFilter,
                ExceptionService.requireOneOf("code", code, ExceptionService.CODES), invoiceId, pageable),
                ExceptionSummaryResponse::from);
    }

    @GetMapping("/{id}")
    public ExceptionResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return ExceptionResponse.from(exceptions.get(principal, id));
    }

    @PostMapping("/{id}/notes")
    public ExceptionResponse addNote(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody NoteRequest request) {
        return ExceptionResponse.from(exceptions.addNote(principal, id, request.note()));
    }

    public record NoteRequest(@NotBlank @Size(min = 3, max = 1000) String note) {
    }

    public record InvoiceRefResponse(UUID id, String reference, String status) {
    }

    public record ExceptionSummaryResponse(UUID id, String code, String severity, String status,
            InvoiceRefResponse invoice, Integer invoiceLine, Integer poLine, String expected, String actual,
            String message, Instant openedAt, Instant resolvedAt, long noteCount) {

        static ExceptionSummaryResponse from(ExceptionService.Summary s) {
            return new ExceptionSummaryResponse(s.id(), s.code(), s.severity(), s.status(),
                    new InvoiceRefResponse(s.invoiceId(), s.invoiceReference(), s.invoiceStatus()),
                    s.invoiceLineNumber(), s.purchaseOrderLineNumber(), s.expectedValue(), s.actualValue(),
                    s.message(), s.openedAt(), s.resolvedAt(), s.noteCount());
        }
    }

    public record EventResponse(String type, Instant occurredAt, String actor, String actorTitle, String note,
            Integer runNumber) {

        static EventResponse from(ExceptionService.Event e) {
            return new EventResponse(e.type(), e.occurredAt(), e.actorDisplayName(), e.actorTitle(), e.note(),
                    e.runNumber());
        }
    }

    public record ExceptionResponse(UUID id, String code, String severity, String status, InvoiceRefResponse invoice,
            Integer invoiceLine, Integer poLine, String expected, String actual, String message, Instant openedAt,
            Instant resolvedAt, long noteCount, Integer openedByRun, Integer lastSeenRun, Integer resolvedByRun,
            String resolutionType, UUID previousExceptionId, List<EventResponse> events) {

        static ExceptionResponse from(ExceptionService.Detail d) {
            ExceptionService.Summary s = d.exception();
            return new ExceptionResponse(s.id(), s.code(), s.severity(), s.status(),
                    new InvoiceRefResponse(s.invoiceId(), s.invoiceReference(), s.invoiceStatus()),
                    s.invoiceLineNumber(), s.purchaseOrderLineNumber(), s.expectedValue(), s.actualValue(),
                    s.message(), s.openedAt(), s.resolvedAt(), s.noteCount(), d.openedByRun(), d.lastSeenRun(),
                    d.resolvedByRun(), d.resolutionType(), d.previousExceptionId(),
                    d.events().stream().map(EventResponse::from).toList());
        }
    }
}
