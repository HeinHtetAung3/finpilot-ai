package com.finpilot.purchaseorder.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/** Read models returned by {@link PurchaseOrderService}; entities never leave the service layer. */
public final class PurchaseOrderViews {

    private PurchaseOrderViews() {
    }

    public record Summary(UUID id, String poNumber, SupplierSummary supplier, CurrencyCode currency,
            LocalDate orderDate, LocalDate expectedDeliveryDate, PurchaseOrderStatus status, BigDecimal totalAmount,
            long lineCount, Instant createdAt) {
    }

    public record Detail(UUID id, String poNumber, SupplierSummary supplier, CurrencyCode currency,
            LocalDate orderDate, LocalDate expectedDeliveryDate, PurchaseOrderStatus status, String notes,
            BigDecimal totalAmount, List<Line> lines, long version, Instant issuedAt, Instant cancelledAt,
            String cancelReason, Instant closedAt, String closeReason, Instant createdAt, Instant updatedAt) {
    }

    public record Line(UUID id, int lineNumber, String itemCode, String description, BigDecimal quantity,
            String unitOfMeasure, BigDecimal unitPrice, BigDecimal lineAmount) {
    }
}
