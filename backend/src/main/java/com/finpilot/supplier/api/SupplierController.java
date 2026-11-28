package com.finpilot.supplier.api;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.supplier.api.SupplierRequests.CreateSupplierRequest;
import com.finpilot.supplier.api.SupplierRequests.UpdateSupplierRequest;
import com.finpilot.supplier.application.SupplierService;
import com.finpilot.supplier.application.SupplierView;
import com.finpilot.supplier.domain.SupplierStatus;

import jakarta.validation.Valid;

/**
 * Supplier endpoints (docs/api-design.md §3.3). Reads are open to any identity of the workspace; changes need the
 * AP_CLERK role (enforced in {@link SupplierService}). There is no DELETE: suppliers are deactivated (WF-02).
 */
@RestController
@RequestMapping("/api/v1/suppliers")
public class SupplierController {

    /** API sort field → entity property. Only these can be sorted on. */
    private static final Map<String, String> SORTABLE = Map.of(
            "name", "name",
            "supplierCode", "supplierCode",
            "createdAt", "createdAt");
    private static final int MAX_QUERY_LENGTH = 100;

    private final SupplierService suppliers;

    public SupplierController(SupplierService suppliers) {
        this.suppliers = suppliers;
    }

    @GetMapping
    public PageResponse<SupplierResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        if (q != null && q.length() > MAX_QUERY_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "q must be at most " + MAX_QUERY_LENGTH + " characters.");
        }
        Pageable pageable = PageRequests.of(page, size, sort, SORTABLE, Sort.by("name"), "id");
        return PageResponse.from(suppliers.list(principal, parseStatus(status), parseCurrency(currency), q, pageable),
                SupplierResponse::from);
    }

    @PostMapping
    public ResponseEntity<SupplierResponse> create(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody CreateSupplierRequest request) {
        SupplierView created = suppliers.create(principal, request.supplierCode(), request.details());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(SupplierResponse.from(created));
    }

    @GetMapping("/{id}")
    public SupplierResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return SupplierResponse.from(suppliers.get(principal, id));
    }

    @PutMapping("/{id}")
    public SupplierResponse update(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody UpdateSupplierRequest request) {
        return SupplierResponse.from(suppliers.update(principal, id, request.version(), request.details()));
    }

    @PostMapping("/{id}/deactivate")
    public SupplierResponse deactivate(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return SupplierResponse.from(suppliers.deactivate(principal, id));
    }

    @PostMapping("/{id}/reactivate")
    public SupplierResponse reactivate(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return SupplierResponse.from(suppliers.reactivate(principal, id));
    }

    private static CurrencyCode parseCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return null;
        }
        try {
            return CurrencyCode.valueOf(currency);
        }
        catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "currency must be one of " + java.util.Arrays.toString(CurrencyCode.values()) + ".");
        }
    }

    private static SupplierStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return SupplierStatus.valueOf(status);
        }
        catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER", "status must be ACTIVE or INACTIVE.");
        }
    }
}
