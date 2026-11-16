package com.finpilot.purchaseorder.api;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.purchaseorder.api.PurchaseOrderRequests.CancelRequest;
import com.finpilot.purchaseorder.api.PurchaseOrderRequests.CloseRequest;
import com.finpilot.purchaseorder.api.PurchaseOrderRequests.PurchaseOrderRequest;
import com.finpilot.purchaseorder.api.PurchaseOrderResponses.PurchaseOrderResponse;
import com.finpilot.purchaseorder.api.PurchaseOrderResponses.PurchaseOrderSummaryResponse;
import com.finpilot.purchaseorder.application.PurchaseOrderService;
import com.finpilot.purchaseorder.application.PurchaseOrderViews.Detail;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;

/** Purchase order endpoints (docs/api-design.md §3.4). Changes need AP_CLERK (enforced in the service). */
@RestController
@RequestMapping("/api/v1/purchase-orders")
public class PurchaseOrderController {

    private static final Map<String, String> SORTABLE = Map.of(
            "poNumber", "poNumber",
            "orderDate", "orderDate",
            "createdAt", "createdAt");
    private static final int MAX_QUERY_LENGTH = 50;

    private final PurchaseOrderService orders;

    public PurchaseOrderController(PurchaseOrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public PageResponse<PurchaseOrderSummaryResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) String status,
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
                Sort.by(Sort.Order.desc("orderDate"), Sort.Order.desc("poNumber")), "id");
        return PageResponse.from(orders.list(principal, parseStatus(status), supplierId, q, pageable),
                PurchaseOrderSummaryResponse::from);
    }

    @PostMapping
    public ResponseEntity<PurchaseOrderResponse> create(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody PurchaseOrderRequest request) {
        if (request.version() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "version must not be sent on create.");
        }
        Detail created = orders.create(principal, request.toDraft());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(PurchaseOrderResponse.from(created));
    }

    @GetMapping("/{id}")
    public PurchaseOrderResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return PurchaseOrderResponse.from(orders.get(principal, id));
    }

    @PutMapping("/{id}")
    public PurchaseOrderResponse update(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody PurchaseOrderRequest request) {
        if (request.version() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "version is required on update.");
        }
        return PurchaseOrderResponse.from(orders.update(principal, id, request.version(), request.toDraft()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> discard(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        orders.discardDraft(principal, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/issue")
    public PurchaseOrderResponse issue(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return PurchaseOrderResponse.from(orders.issue(principal, id));
    }

    @PostMapping("/{id}/cancel")
    public PurchaseOrderResponse cancel(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody CancelRequest request) {
        return PurchaseOrderResponse.from(orders.cancel(principal, id, request.reason()));
    }

    @PostMapping("/{id}/close")
    public PurchaseOrderResponse close(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody CloseRequest request) {
        return PurchaseOrderResponse.from(orders.close(principal, id, request.reason()));
    }

    private static PurchaseOrderStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return PurchaseOrderStatus.valueOf(status);
        }
        catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "status must be one of " + java.util.Arrays.stream(PurchaseOrderStatus.values())
                            .map(Enum::name).collect(java.util.stream.Collectors.joining(", ")) + ".");
        }
    }
}
