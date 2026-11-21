package com.finpilot.invoice.seed;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.persistence.InvoiceEntity;
import com.finpilot.invoice.persistence.InvoiceRepository;
import com.finpilot.purchaseorder.seed.SeededPurchaseOrders;
import com.finpilot.supplier.seed.SeededSuppliers;

/**
 * Seed version 5: three draft invoices shaped for the matching scenarios (business-workflows §5.1), so a visitor can
 * open matching (Phase 7) with realistic cases right away:
 * <ul>
 *   <li>AP-000001 → PO-000004: bills exactly what was ordered and received (clean match);</li>
 *   <li>AP-000002 → PO-000002: bills 10 although only 6 were received (quantity exceeds receipts);</li>
 *   <li>AP-000003 → PO-000003: unit price 105.00 against 100.00 ordered (price mismatch).</li>
 * </ul>
 * Header totals are stated as a supplier would print them (net + tax). The visitor's first own invoice is AP-000004.
 */
@Component
public class InvoiceSeeder implements WorkspaceSeeder {

    private record SeedInvoice(String supplierCode, String poNumber, String supplierNumber, int invoicedDaysAgo,
            CurrencyCode currency, String description, String quantity, String unitPrice, String subtotal,
            String tax, String total) {
    }

    static final List<SeedInvoice> INVOICES = List.of(
            new SeedInvoice("BLUEPEAK-03", "PO-000004", "BP-2026-0411", 5, CurrencyCode.USD,
                    "On-site IT support", "8", "95.00", "760.00", "60.80", "820.80"),
            new SeedInvoice("COPPER-02", "PO-000002", "CF-88231", 4, CurrencyCode.EUR,
                    "Pallet transport, Berlin to Hamburg (fictional route)", "10", "180.00", "1800.00", "342.00",
                    "2142.00"),
            new SeedInvoice("BLUEPEAK-03", "PO-000003", "BP-2026-0398", 2, CurrencyCode.USD,
                    "USB-C laptop docking station", "5", "105.00", "525.00", "42.00", "567.00"));

    private final InvoiceRepository invoices;
    private final WorkspaceSequenceService sequences;

    public InvoiceSeeder(InvoiceRepository invoices, WorkspaceSequenceService sequences) {
        this.invoices = invoices;
        this.sequences = sequences;
    }

    @Override
    public int order() {
        return 400;
    }

    @Override
    public String name() {
        return "invoices";
    }

    @Override
    public void seed(SeedContext context) {
        SeededSuppliers suppliers = context.require(SeededSuppliers.class);
        SeededPurchaseOrders orders = context.require(SeededPurchaseOrders.class);
        Map<String, UUID> ids = new LinkedHashMap<>();
        for (SeedInvoice s : INVOICES) {
            InvoiceDraft draft = new InvoiceDraft(suppliers.get(s.supplierCode()).getId(), orders.id(s.poNumber()),
                    s.supplierNumber(), context.daysAgo(s.invoicedDaysAgo()),
                    context.daysAgo(s.invoicedDaysAgo()).plusDays(30), s.currency(), new BigDecimal(s.subtotal()),
                    new BigDecimal(s.tax()), new BigDecimal(s.total()), null,
                    List.of(new InvoiceDraft.Line(orders.lineIds(s.poNumber()).get(0), s.description(),
                            new BigDecimal(s.quantity()), new BigDecimal(s.unitPrice()))));
            String reference = sequences.nextNumber(context.workspaceId(), DocumentSequence.INVOICE);
            ids.put(reference, invoices.save(InvoiceEntity.createDraft(context.workspaceId(), reference, draft,
                    InvoiceSource.MANUAL, null, context.createdAt())).getId());
        }
        context.publish(SeededInvoices.class, new SeededInvoices(ids));
    }
}
