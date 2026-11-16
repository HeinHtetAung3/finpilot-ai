package com.finpilot.goodsreceipt.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;

/** Read models returned by {@link GoodsReceiptService}; entities never leave the service layer. */
public final class GoodsReceiptViews {

    private GoodsReceiptViews() {
    }

    public record OrderRef(UUID id, String poNumber) {
    }

    public record Summary(UUID id, String receiptNumber, OrderRef purchaseOrder, LocalDate receivedDate,
            long lineCount, Instant createdAt) {
    }

    public record Line(UUID id, UUID purchaseOrderItemId, int lineNumber, String description, String unitOfMeasure,
            BigDecimal quantityReceived) {
    }

    public record Detail(UUID id, String receiptNumber, OrderRef purchaseOrder, LocalDate receivedDate, String notes,
            List<Line> lines, Instant createdAt) {
    }

    /** Ordered / received / remaining per PO line, plus the order's receipts (PO detail progress, WF-14). */
    public record OrderReceiving(UUID purchaseOrderId, String poNumber, PurchaseOrderStatus status,
            List<LineProgress> lines, List<Summary> receipts) {
    }

    public record LineProgress(UUID purchaseOrderItemId, int lineNumber, String description, String unitOfMeasure,
            BigDecimal quantityOrdered, BigDecimal quantityReceived, BigDecimal quantityRemaining) {
    }

    /** One requested receipt line (already validated for shape by the API layer). */
    public record RequestedLine(UUID purchaseOrderItemId, BigDecimal quantity) {
    }
}
