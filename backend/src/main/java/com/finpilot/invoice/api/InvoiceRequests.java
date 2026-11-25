package com.finpilot.invoice.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.invoice.domain.InvoiceDraft;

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
 * Invoice request DTOs (docs/api-design.md §3.6). Amounts, quantities and prices arrive as decimal strings (or
 * numbers) and bind to {@link BigDecimal}, limited to the decimals the database stores. Clients never send line
 * numbers or line amounts (unknown properties are rejected) and never the internal reference.
 *
 * <p>Header amounts are taken <em>as printed</em>: they are not required to add up (matching rule M9 reports that).
 */
public final class InvoiceRequests {

    private InvoiceRequests() {
    }

    public record LineRequest(
            UUID purchaseOrderItemId,
            @NotBlank @Size(max = 300) String description,
            @NotNull @Positive @DecimalMax("1000000") @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull @PositiveOrZero @DecimalMax("10000000") @Digits(integer = 15, fraction = 4)
            BigDecimal unitPrice) {

        InvoiceDraft.Line toLine() {
            return new InvoiceDraft.Line(purchaseOrderItemId, description, quantity, unitPrice);
        }
    }

    public record InvoiceRequest(
            @NotNull UUID supplierId,
            UUID purchaseOrderId,
            @NotBlank @Size(max = 50)
            @Pattern(regexp = ".*[A-Za-z0-9].*", message = "must contain at least one letter or digit")
            String invoiceNumber,
            @NotNull LocalDate invoiceDate,
            LocalDate dueDate,
            @NotBlank @Pattern(regexp = CurrencyCode.PATTERN, message = "must be one of USD, EUR, GBP")
            String currency,
            @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 2) BigDecimal subtotalAmount,
            @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 2) BigDecimal taxAmount,
            @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 2) BigDecimal totalAmount,
            @Size(max = 1000) String notes,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull LineRequest> lines,
            /** Required on update (optimistic locking); must be absent on create. */
            @Min(0) Long version) {

        @AssertTrue(message = "dueDate must not be before invoiceDate")
        boolean isDueAfterInvoiceDate() {
            return dueDate == null || invoiceDate == null || !dueDate.isBefore(invoiceDate);
        }

        public InvoiceDraft toDraft() {
            return new InvoiceDraft(supplierId, purchaseOrderId, invoiceNumber, invoiceDate, dueDate,
                    CurrencyCode.valueOf(currency), subtotalAmount, taxAmount, totalAmount, notes,
                    lines.stream().map(LineRequest::toLine).toList());
        }
    }
}
