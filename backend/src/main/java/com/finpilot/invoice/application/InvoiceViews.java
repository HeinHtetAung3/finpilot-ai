package com.finpilot.invoice.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/** Read models returned by {@link InvoiceService}; entities never leave the service layer. */
public final class InvoiceViews {

    private InvoiceViews() {
    }

    public record OrderRef(UUID id, String poNumber) {
    }

    public record Summary(UUID id, String reference, SupplierSummary supplier, OrderRef purchaseOrder,
            String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, CurrencyCode currency,
            BigDecimal totalAmount, InvoiceStatus status, MatchStatus matchStatus, long lineCount,
            Instant createdAt) {
    }

    /** The PO line a draft line bills, with its order (so the UI can flag lines of another PO). */
    public record OrderLineRef(UUID id, UUID purchaseOrderId, int lineNumber, String description) {
    }

    public record Line(UUID id, int lineNumber, OrderLineRef purchaseOrderLine, String description,
            BigDecimal quantity, BigDecimal unitPrice, BigDecimal lineAmount) {
    }

    public record DuplicateRef(UUID id, String reference, InvoiceStatus status) {
    }

    public record Detail(UUID id, String reference, SupplierSummary supplier, OrderRef purchaseOrder,
            String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, CurrencyCode currency,
            BigDecimal subtotalAmount, BigDecimal taxAmount, BigDecimal totalAmount, BigDecimal linesTotal,
            InvoiceStatus status, MatchStatus matchStatus, InvoiceSource source, int revision, String notes,
            List<Line> lines, List<DuplicateRef> possibleDuplicates,
            List<InvoiceDocumentService.DocumentView> documents, long version, Instant paymentReadyAt,
            Instant createdAt, Instant updatedAt) {
    }
}
