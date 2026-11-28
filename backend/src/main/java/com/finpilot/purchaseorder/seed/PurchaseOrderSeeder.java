package com.finpilot.purchaseorder.seed;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft.Line;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository;
import com.finpilot.supplier.seed.SeededSuppliers;

/**
 * Seed version 3: five fictional purchase orders shaped for the BRD §8 demo scenarios (business-workflows §5.1).
 * Receipts (seed v4, {@code GoodsReceiptSeeder}) and invoices for PO-000001..PO-000004 are added by later seeders; PO-000005 stays a draft to demonstrate
 * issuing. Numbers come from the workspace sequence, so the visitor's first own PO is PO-000007 (seed v8).
 */
@Component
public class PurchaseOrderSeeder implements WorkspaceSeeder {

    private record SeedOrder(String supplierCode, CurrencyCode currency, int orderedDaysAgo, boolean issue,
            List<Line> lines) {
    }

    private static Line line(String code, String description, String qty, String uom, String price) {
        return new Line(code, description, new BigDecimal(qty), uom, new BigDecimal(price));
    }

    static final List<SeedOrder> ORDERS = List.of(
            // PO-000001 — happy path (fully received + invoiced later)
            new SeedOrder("HARBOR-01", CurrencyCode.GBP, 30, true, List.of(
                    line("PAP-A4-80", "A4 copy paper, 80 gsm (box of 5 reams)", "20", "BOX", "24.5000"),
                    line("PEN-BL-50", "Ballpoint pens, blue (pack of 50)", "10", "PACK", "12.9000"))),
            // PO-000002 — partial receipt scenario (10 ordered, 6 received later)
            new SeedOrder("COPPER-02", CurrencyCode.EUR, 25, true, List.of(
                    line("PLT-TRN", "Pallet transport, Berlin to Hamburg (fictional route)", "10", "EA", "180.0000"))),
            // PO-000003 — price mismatch scenario (invoice will say 105.00)
            new SeedOrder("BLUEPEAK-03", CurrencyCode.USD, 20, true, List.of(
                    line("DOCK-USB-C", "USB-C laptop docking station", "5", "EA", "100.0000"))),
            // PO-000004 — clean match ready to submit
            new SeedOrder("BLUEPEAK-03", CurrencyCode.USD, 15, true, List.of(
                    line("SUP-ONSITE", "On-site IT support", "8", "HR", "95.0000"))),
            // PO-000005 — draft, to demonstrate editing and issuing
            new SeedOrder("HARBOR-01", CurrencyCode.GBP, 3, false, List.of(
                    line("ORG-DESK", "Desk organiser, recycled plastic", "15", "EA", "8.7500"))),
            // PO-000006 — fully received; its invoices end payment-ready and rejected (seed v8)
            new SeedOrder("BLUEPEAK-03", CurrencyCode.USD, 40, true, List.of(
                    line("KBD-WL-SET", "Wireless keyboard and mouse set", "12", "EA", "45.0000"),
                    line("MON-27-QHD", "27-inch monitor, QHD", "4", "EA", "210.0000"))));

    private final PurchaseOrderRepository orders;
    private final WorkspaceSequenceService sequences;

    public PurchaseOrderSeeder(PurchaseOrderRepository orders, WorkspaceSequenceService sequences) {
        this.orders = orders;
        this.sequences = sequences;
    }

    @Override
    public int order() {
        return 300;
    }

    @Override
    public String name() {
        return "purchase-orders";
    }

    @Override
    public void seed(SeedContext context) {
        SeededSuppliers suppliers = context.require(SeededSuppliers.class);
        Map<String, PurchaseOrderEntity> byNumber = new LinkedHashMap<>();
        for (SeedOrder o : ORDERS) {
            PurchaseOrderDraft draft = new PurchaseOrderDraft(suppliers.get(o.supplierCode()).getId(), o.currency(),
                    context.daysAgo(o.orderedDaysAgo()), context.daysAgo(o.orderedDaysAgo()).plusDays(7),
                    null, o.lines());
            String number = sequences.nextNumber(context.workspaceId(), DocumentSequence.PURCHASE_ORDER);
            PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(context.workspaceId(), number, draft, null,
                    context.createdAt());
            if (o.issue()) {
                order.issue(null, context.createdAt());
            }
            byNumber.put(number, orders.save(order));
        }
        context.publish(SeededPurchaseOrders.class, new SeededPurchaseOrders(byNumber));
    }
}
