package com.finpilot.purchaseorder.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Purchase order request DTOs (docs/api-design.md §3.4). Money and quantities arrive as decimal strings (or numbers)
 * and are bound straight to {@link BigDecimal}; decimal places are limited to what the database stores. Clients never
 * send line numbers or amounts (unknown properties are rejected) — the server computes them.
 *
 * <p>Demo limits (ASSUMPTION): quantity ≤ 1,000,000 and unit price ≤ 10,000,000, so a line amount always fits
 * {@code NUMERIC(19,2)}.
 */
public final class PurchaseOrderRequests {

    private PurchaseOrderRequests() {
    }

    public record LineRequest(
            @Size(max = 40) String itemCode,
            @NotBlank @Size(max = 300) String description,
            @NotNull @Positive @DecimalMax("1000000") @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotBlank @Size(max = 10) String unitOfMeasure,
            @NotNull @PositiveOrZero @DecimalMax("10000000") @Digits(integer = 15, fraction = 4) BigDecimal unitPrice) {

        PurchaseOrderDraft.Line toLine() {
            return new PurchaseOrderDraft.Line(itemCode, description, quantity, unitOfMeasure, unitPrice);
        }
    }

    public record PurchaseOrderRequest(
            @NotNull UUID supplierId,
            @NotBlank @Pattern(regexp = CurrencyCode.PATTERN, message = "must be one of USD, EUR, GBP") String currency,
            @NotNull LocalDate orderDate,
            LocalDate expectedDeliveryDate,
            @Size(max = 1000) String notes,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull LineRequest> lines,
            /** Required on update (optimistic locking); must be absent on create. */
            @Min(0) Long version) {

        @AssertTrue(message = "expectedDeliveryDate must not be before orderDate")
        boolean isDeliveryAfterOrder() {
            return expectedDeliveryDate == null || orderDate == null || !expectedDeliveryDate.isBefore(orderDate);
        }

        PurchaseOrderDraft toDraft() {
            return new PurchaseOrderDraft(supplierId, CurrencyCode.valueOf(currency), orderDate,
                    expectedDeliveryDate, notes, lines.stream().map(LineRequest::toLine).toList());
        }
    }

    public record CancelRequest(@NotBlank @Size(min = 10, max = 500) String reason) {
    }

    /** Short close (D-D2); same reason rule as cancelling. */
    public record CloseRequest(@NotBlank @Size(min = 10, max = 500) String reason) {
    }
}
