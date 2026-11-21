package com.finpilot.invoice.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditTrail;
import com.finpilot.common.money.Money;
import com.finpilot.invoice.application.InvoiceDocumentService;
import com.finpilot.invoice.application.InvoiceViews;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/**
 * Invoice response DTOs. Amounts, quantities and prices are fixed-scale strings ({@code "1250.00"}, {@code "10.000"},
 * {@code "180.0000"}), never floats. {@code linesTotal} is Σ server-computed line amounts, shown next to the stated
 * subtotal so differences are visible before matching runs.
 */
public final class InvoiceResponses {

    private InvoiceResponses() {
    }

    public record SupplierRef(UUID id, String supplierCode, String name, String status) {

        static SupplierRef of(SupplierSummary s) {
            return new SupplierRef(s.id(), s.supplierCode(), s.name(), s.status().name());
        }
    }

    public record OrderRef(UUID id, String poNumber) {

        static OrderRef of(InvoiceViews.OrderRef ref) {
            return ref == null ? null : new OrderRef(ref.id(), ref.poNumber());
        }
    }

    public record InvoiceSummaryResponse(UUID id, String reference, SupplierRef supplier, OrderRef purchaseOrder,
            String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, String currency, String totalAmount,
            String status, String matchStatus, long lineCount, Instant createdAt) {

        static InvoiceSummaryResponse from(InvoiceViews.Summary s) {
            return new InvoiceSummaryResponse(s.id(), s.reference(), SupplierRef.of(s.supplier()),
                    OrderRef.of(s.purchaseOrder()), s.invoiceNumber(), s.invoiceDate(), s.dueDate(),
                    s.currency().name(), Money.formatAmount(s.totalAmount()), s.status().name(),
                    s.matchStatus().name(), s.lineCount(), s.createdAt());
        }
    }

    public record OrderLineRef(UUID id, UUID purchaseOrderId, int lineNumber, String description) {

        static OrderLineRef of(InvoiceViews.OrderLineRef ref) {
            return ref == null ? null : new OrderLineRef(ref.id(), ref.purchaseOrderId(), ref.lineNumber(),
                    ref.description());
        }
    }

    public record LineResponse(UUID id, int lineNumber, OrderLineRef purchaseOrderLine, String description,
            String quantity, String unitPrice, String lineAmount) {

        static LineResponse from(InvoiceViews.Line l) {
            return new LineResponse(l.id(), l.lineNumber(), OrderLineRef.of(l.purchaseOrderLine()), l.description(),
                    Money.formatQuantity(l.quantity()), Money.formatUnitPrice(l.unitPrice()),
                    Money.formatAmount(l.lineAmount()));
        }
    }

    public record DuplicateRef(UUID id, String reference, String status) {
    }

    /** Document metadata; the bytes are fetched from the scoped content/preview endpoints, never a public URL. */
    public record DocumentResponse(UUID id, String filename, String mediaType, long sizeBytes, Instant uploadedAt) {

        static DocumentResponse from(InvoiceDocumentService.DocumentView d) {
            return new DocumentResponse(d.id(), d.filename(), d.mediaType(), d.sizeBytes(), d.uploadedAt());
        }
    }

    public record InvoiceResponse(UUID id, String reference, SupplierRef supplier, OrderRef purchaseOrder,
            String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, String currency, String subtotalAmount,
            String taxAmount, String totalAmount, String linesTotal, String status, String matchStatus,
            String source, int revision, String notes, List<LineResponse> lines,
            List<DuplicateRef> possibleDuplicates, List<DocumentResponse> documents, long version,
            Instant paymentReadyAt, Instant createdAt,
            Instant updatedAt) {

        static InvoiceResponse from(InvoiceViews.Detail d) {
            return new InvoiceResponse(d.id(), d.reference(), SupplierRef.of(d.supplier()),
                    OrderRef.of(d.purchaseOrder()), d.invoiceNumber(), d.invoiceDate(), d.dueDate(),
                    d.currency().name(), Money.formatAmount(d.subtotalAmount()), Money.formatAmount(d.taxAmount()),
                    Money.formatAmount(d.totalAmount()), Money.formatAmount(d.linesTotal()), d.status().name(),
                    d.matchStatus().name(), d.source().name(), d.revision(), d.notes(),
                    d.lines().stream().map(LineResponse::from).toList(),
                    d.possibleDuplicates().stream()
                            .map(x -> new DuplicateRef(x.id(), x.reference(), x.status().name())).toList(),
                    d.documents().stream().map(DocumentResponse::from).toList(), d.version(), d.paymentReadyAt(), d.createdAt(), d.updatedAt());
        }
    }

    /** One audit entry of an invoice's history (actor snapshot, action, allow-listed changes). */
    public record HistoryEntryResponse(Instant occurredAt, String action, String summary, String actorDisplayName,
            String actorRoles, Map<String, AuditEvent.Change> changes) {

        static HistoryEntryResponse from(AuditTrail.Entry e) {
            return new HistoryEntryResponse(e.occurredAt(), e.action(), e.summary(), e.actorDisplayName(),
                    e.actorRoles(), e.changes());
        }
    }
}
