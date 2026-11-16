package com.finpilot.goodsreceipt.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.Money;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews;

/** Goods receipt response DTOs. Quantities are fixed-scale strings ({@code "6.000"}), never floats. */
public final class GoodsReceiptResponses {

    private GoodsReceiptResponses() {
    }

    public record OrderRefResponse(UUID id, String poNumber) {

        static OrderRefResponse from(GoodsReceiptViews.OrderRef ref) {
            return new OrderRefResponse(ref.id(), ref.poNumber());
        }
    }

    public record GoodsReceiptSummaryResponse(UUID id, String receiptNumber, OrderRefResponse purchaseOrder,
            LocalDate receivedDate, long lineCount, Instant createdAt) {

        static GoodsReceiptSummaryResponse from(GoodsReceiptViews.Summary s) {
            return new GoodsReceiptSummaryResponse(s.id(), s.receiptNumber(), OrderRefResponse.from(s.purchaseOrder()),
                    s.receivedDate(), s.lineCount(), s.createdAt());
        }
    }

    public record LineResponse(UUID id, UUID purchaseOrderItemId, int lineNumber, String description,
            String unitOfMeasure, String quantityReceived) {

        static LineResponse from(GoodsReceiptViews.Line l) {
            return new LineResponse(l.id(), l.purchaseOrderItemId(), l.lineNumber(), l.description(),
                    l.unitOfMeasure(), Money.formatQuantity(l.quantityReceived()));
        }
    }

    public record GoodsReceiptResponse(UUID id, String receiptNumber, OrderRefResponse purchaseOrder,
            LocalDate receivedDate, String notes, List<LineResponse> lines, Instant createdAt) {

        static GoodsReceiptResponse from(GoodsReceiptViews.Detail d) {
            return new GoodsReceiptResponse(d.id(), d.receiptNumber(), OrderRefResponse.from(d.purchaseOrder()),
                    d.receivedDate(), d.notes(), d.lines().stream().map(LineResponse::from).toList(), d.createdAt());
        }
    }

    public record LineProgressResponse(UUID purchaseOrderItemId, int lineNumber, String description,
            String unitOfMeasure, String quantityOrdered, String quantityReceived, String quantityRemaining) {

        static LineProgressResponse from(GoodsReceiptViews.LineProgress p) {
            return new LineProgressResponse(p.purchaseOrderItemId(), p.lineNumber(), p.description(),
                    p.unitOfMeasure(), Money.formatQuantity(p.quantityOrdered()),
                    Money.formatQuantity(p.quantityReceived()), Money.formatQuantity(p.quantityRemaining()));
        }
    }

    /** {@code GET /purchase-orders/{id}/receipts}: per-line progress plus the order's receipts. */
    public record OrderReceivingResponse(UUID purchaseOrderId, String poNumber, String status,
            List<LineProgressResponse> lines, List<GoodsReceiptSummaryResponse> receipts) {

        static OrderReceivingResponse from(GoodsReceiptViews.OrderReceiving r) {
            return new OrderReceivingResponse(r.purchaseOrderId(), r.poNumber(), r.status().name(),
                    r.lines().stream().map(LineProgressResponse::from).toList(),
                    r.receipts().stream().map(GoodsReceiptSummaryResponse::from).toList());
        }
    }
}
