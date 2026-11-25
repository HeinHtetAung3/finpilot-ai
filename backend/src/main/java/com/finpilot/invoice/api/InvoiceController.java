package com.finpilot.invoice.api;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.invoice.api.InvoiceRequests.InvoiceRequest;
import com.finpilot.invoice.api.InvoiceResponses.HistoryEntryResponse;
import com.finpilot.invoice.api.InvoiceResponses.InvoiceResponse;
import com.finpilot.invoice.api.InvoiceResponses.InvoiceSummaryResponse;
import com.finpilot.invoice.application.InvoiceService;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;

/** Invoice endpoints (docs/api-design.md §3.6), draft lifecycle. Changes need AP_CLERK (enforced in the service). */
@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

    private static final Map<String, String> SORTABLE = Map.of(
            "reference", "reference",
            "invoiceDate", "invoiceDate",
            "dueDate", "dueDate",
            "createdAt", "createdAt");
    private static final int MAX_QUERY_LENGTH = 50;

    private final InvoiceService invoices;

    public InvoiceController(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @GetMapping
    public PageResponse<InvoiceSummaryResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String matchStatus,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        if (q != null && q.length() > MAX_QUERY_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "q must be at most " + MAX_QUERY_LENGTH + " characters.");
        }
        Pageable pageable = PageRequests.of(page, size, sort, SORTABLE,
                Sort.by(Sort.Order.desc("invoiceDate"), Sort.Order.desc("reference")), "id");
        return PageResponse.from(invoices.list(principal, parse(InvoiceStatus.class, "status", status),
                parse(MatchStatus.class, "matchStatus", matchStatus), supplierId, q, pageable),
                InvoiceSummaryResponse::from);
    }

    @PostMapping
    public ResponseEntity<InvoiceResponse> create(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody InvoiceRequest request) {
        if (request.version() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "version must not be sent on create.");
        }
        InvoiceResponse created = InvoiceResponse.from(invoices.create(principal, request.toDraft()));
        return ResponseEntity.created(URI.create("/api/v1/invoices/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public InvoiceResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return InvoiceResponse.from(invoices.get(principal, id));
    }

    @PutMapping("/{id}")
    public InvoiceResponse update(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody InvoiceRequest request) {
        if (request.version() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "version is required on update.");
        }
        return InvoiceResponse.from(invoices.update(principal, id, request.version(), request.toDraft()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> discard(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        invoices.discardDraft(principal, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/revise")
    public InvoiceResponse revise(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return InvoiceResponse.from(invoices.revise(principal, id));
    }

    @PostMapping("/{id}/payment-ready")
    public InvoiceResponse markPaymentReady(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID id) {
        return InvoiceResponse.from(invoices.markPaymentReady(principal, id));
    }

    @GetMapping("/{id}/history")
    public List<HistoryEntryResponse> history(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID id) {
        return invoices.history(principal, id).stream().map(HistoryEntryResponse::from).toList();
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        }
        catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER", name + " must be one of "
                    + Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "))
                    + ".");
        }
    }
}
