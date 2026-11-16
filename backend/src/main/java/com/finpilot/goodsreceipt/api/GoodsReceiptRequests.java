package com.finpilot.goodsreceipt.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.goodsreceipt.application.GoodsReceiptViews.RequestedLine;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Goods receipt request DTOs (docs/api-design.md §3.5). Quantities arrive as decimal strings (or numbers) and bind to
 * {@link BigDecimal}, limited to the 3 decimals the database stores. Rules that need the order (ordered quantity,
 * order date, line ownership) are checked by the service under the PO row lock.
 */
public final class GoodsReceiptRequests {

    private GoodsReceiptRequests() {
    }

    public record LineRequest(
            @NotNull UUID purchaseOrderItemId,
            @NotNull @Positive @DecimalMax("1000000") @Digits(integer = 9, fraction = 3) BigDecimal quantity) {

        RequestedLine toLine() {
            return new RequestedLine(purchaseOrderItemId, quantity);
        }
    }

    public record PostGoodsReceiptRequest(
            @NotNull LocalDate receivedDate,
            @Size(max = 1000) String notes,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull LineRequest> lines) {

        /** A PO line appears at most once per receipt (also a unique key in the database). */
        @AssertTrue(message = "each purchase order line may appear only once")
        boolean isNoDuplicateLines() {
            if (lines == null) {
                return true;
            }
            var seen = new HashSet<UUID>();
            return lines.stream().filter(Objects::nonNull).map(LineRequest::purchaseOrderItemId)
                    .filter(Objects::nonNull).allMatch(seen::add);
        }

        List<RequestedLine> toLines() {
            return lines.stream().map(LineRequest::toLine).toList();
        }
    }
}
