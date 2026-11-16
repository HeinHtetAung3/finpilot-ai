package com.finpilot.goodsreceipt.api;

import java.net.URI;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.common.idempotency.IdempotencyService.IdempotentResult;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.goodsreceipt.api.GoodsReceiptRequests.PostGoodsReceiptRequest;
import com.finpilot.goodsreceipt.api.GoodsReceiptResponses.GoodsReceiptResponse;
import com.finpilot.goodsreceipt.api.GoodsReceiptResponses.GoodsReceiptSummaryResponse;
import com.finpilot.goodsreceipt.api.GoodsReceiptResponses.OrderReceivingResponse;
import com.finpilot.goodsreceipt.application.GoodsReceiptService;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.Detail;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;
import tools.jackson.databind.json.JsonMapper;

/** Goods receipt endpoints (docs/api-design.md §3.5). Posting needs AP_CLERK (enforced in the service). */
@RestController
@RequestMapping("/api/v1")
public class GoodsReceiptController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private static final Map<String, String> SORTABLE = Map.of(
            "receiptNumber", "receiptNumber",
            "receivedDate", "receivedDate",
            "createdAt", "createdAt");

    private final GoodsReceiptService receipts;
    private final JsonMapper json;

    public GoodsReceiptController(GoodsReceiptService receipts, JsonMapper json) {
        this.receipts = receipts;
        this.json = json;
    }

    /** Posts a receipt; retrying with the same {@code Idempotency-Key} and body returns the same receipt. */
    @PostMapping("/purchase-orders/{id}/receipts")
    public ResponseEntity<GoodsReceiptResponse> post(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID id,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody PostGoodsReceiptRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED",
                    "Posting a goods receipt requires an Idempotency-Key header, so a retried request cannot "
                            + "receive the goods twice.");
        }
        // Canonical fingerprint: same order + same parsed body = same request (whitespace and key order ignored).
        String fingerprint = "POST /purchase-orders/" + id + "/receipts " + json.writeValueAsString(request);
        IdempotentResult<Detail> result = receipts.post(principal, id, request.receivedDate(), request.notes(),
                request.toLines(), idempotencyKey, fingerprint);
        GoodsReceiptResponse body = GoodsReceiptResponse.from(result.body());
        return ResponseEntity.status(result.status())
                .location(URI.create("/api/v1/goods-receipts/" + body.id()))
                .header("Idempotent-Replayed", Boolean.toString(result.replayed()))
                .body(body);
    }

    @GetMapping("/purchase-orders/{id}/receipts")
    public OrderReceivingResponse forOrder(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return OrderReceivingResponse.from(receipts.forOrder(principal, id));
    }

    @GetMapping("/goods-receipts")
    public PageResponse<GoodsReceiptSummaryResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) UUID purchaseOrderId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER", "to must not be before from.");
        }
        Pageable pageable = PageRequests.of(page, size, sort, SORTABLE,
                Sort.by(Sort.Order.desc("receivedDate"), Sort.Order.desc("receiptNumber")), "id");
        return PageResponse.from(receipts.list(principal, purchaseOrderId, from, to, pageable),
                GoodsReceiptSummaryResponse::from);
    }

    @GetMapping("/goods-receipts/{id}")
    public GoodsReceiptResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return GoodsReceiptResponse.from(receipts.get(principal, id));
    }
}
