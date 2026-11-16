package com.finpilot.purchaseorder.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;

/**
 * Everything a clerk supplies for a draft purchase order (header + complete line list), already validated at the API
 * boundary and normalised here (trimmed text, blank optional values as {@code null}).
 */
public record PurchaseOrderDraft(UUID supplierId, CurrencyCode currency, LocalDate orderDate,
        LocalDate expectedDeliveryDate, String notes, List<Line> lines) {

    public PurchaseOrderDraft {
        Objects.requireNonNull(supplierId, "supplierId");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(orderDate, "orderDate");
        notes = blankToNull(notes);
        lines = List.copyOf(lines);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("A purchase order needs at least one line (WF-10)");
        }
    }

    /** One ordered item. Line numbers and amounts are assigned by the server. */
    public record Line(String itemCode, String description, BigDecimal quantity, String unitOfMeasure,
            BigDecimal unitPrice) {

        public Line {
            itemCode = blankToNull(itemCode);
            description = Objects.requireNonNull(description, "description").strip();
            unitOfMeasure = Objects.requireNonNull(unitOfMeasure, "unitOfMeasure").strip().toUpperCase();
            Objects.requireNonNull(quantity, "quantity");
            Objects.requireNonNull(unitPrice, "unitPrice");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
