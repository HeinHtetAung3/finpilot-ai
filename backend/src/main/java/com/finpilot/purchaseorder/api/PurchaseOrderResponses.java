package com.finpilot.purchaseorder.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.Money;
import com.finpilot.purchaseorder.application.PurchaseOrderViews;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/**
 * Purchase order response DTOs. Quantities, prices and amounts are strings with a fixed scale
 * ({@code "10.000"}, {@code "100.0000"}, {@code "1250.00"}) so no client ever handles them as binary floats.
 */
public final class PurchaseOrderResponses {

    private PurchaseOrderResponses() {
    }

    public record SupplierRef(UUID id, String supplierCode, String name, String status) {

        static SupplierRef of(SupplierSummary s) {
            return new SupplierRef(s.id(), s.supplierCode(), s.name(), s.status().name());
        }
    }

    public record PurchaseOrderSummaryResponse(UUID id, String poNumber, SupplierRef supplier, String currency,
            LocalDate orderDate, LocalDate expectedDeliveryDate, String status, String totalAmount, long lineCount,
            Instant createdAt) {

        static PurchaseOrderSummaryResponse from(PurchaseOrderViews.Summary s) {
            return new PurchaseOrderSummaryResponse(s.id(), s.poNumber(), SupplierRef.of(s.supplier()),
                    s.currency().name(), s.orderDate(), s.expectedDeliveryDate(), s.status().name(),
                    Money.formatAmount(s.totalAmount()), s.lineCount(), s.createdAt());
        }
    }

    public record LineResponse(UUID id, int lineNumber, String itemCode, String description, String quantity,
            String unitOfMeasure, String unitPrice, String lineAmount) {

        static LineResponse from(PurchaseOrderViews.Line l) {
            return new LineResponse(l.id(), l.lineNumber(), l.itemCode(), l.description(),
                    Money.formatQuantity(l.quantity()), l.unitOfMeasure(), Money.formatUnitPrice(l.unitPrice()),
                    Money.formatAmount(l.lineAmount()));
        }
    }

    public record PurchaseOrderResponse(UUID id, String poNumber, SupplierRef supplier, String currency,
            LocalDate orderDate, LocalDate expectedDeliveryDate, String status, String notes, String totalAmount,
            List<LineResponse> lines, long version, Instant issuedAt, Instant cancelledAt, String cancelReason,
            Instant closedAt, String closeReason, Instant createdAt, Instant updatedAt) {

        static PurchaseOrderResponse from(PurchaseOrderViews.Detail d) {
            return new PurchaseOrderResponse(d.id(), d.poNumber(), SupplierRef.of(d.supplier()), d.currency().name(),
                    d.orderDate(), d.expectedDeliveryDate(), d.status().name(), d.notes(),
                    Money.formatAmount(d.totalAmount()), d.lines().stream().map(LineResponse::from).toList(),
                    d.version(), d.issuedAt(), d.cancelledAt(), d.cancelReason(), d.closedAt(), d.closeReason(),
                    d.createdAt(), d.updatedAt());
        }
    }
}
