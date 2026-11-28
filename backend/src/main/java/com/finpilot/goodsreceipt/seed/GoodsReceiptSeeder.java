package com.finpilot.goodsreceipt.seed;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.goodsreceipt.application.GoodsReceiptPosting;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.RequestedLine;
import com.finpilot.purchaseorder.seed.SeededPurchaseOrders;

/**
 * Seed version 4: receipts for the demo scenarios (business-workflows §5.1), posted through the same
 * {@link GoodsReceiptPosting} rules as the API, so the seed can never contain an over-receipt.
 * <ul>
 *   <li>PO-000001, PO-000003, PO-000004: fully received → {@code RECEIVED};</li>
 *   <li>PO-000002: 6 of 10 received → {@code PARTIALLY_RECEIVED} (quantity-exceeds-receipts scenario).</li>
 * </ul>
 * Receipt numbers come from the workspace sequence, so the visitor's first own receipt is GR-000006 (seed v8).
 */
@Component
public class GoodsReceiptSeeder implements WorkspaceSeeder {

    private record SeedReceipt(String poNumber, int receivedDaysAgo, List<String> quantities) {
    }

    static final List<SeedReceipt> RECEIPTS = List.of(
            new SeedReceipt("PO-000001", 25, List.of("20", "10")),
            new SeedReceipt("PO-000002", 20, List.of("6")),
            new SeedReceipt("PO-000003", 16, List.of("5")),
            new SeedReceipt("PO-000004", 10, List.of("8")),
            new SeedReceipt("PO-000006", 35, List.of("12", "4")));

    private final GoodsReceiptPosting posting;

    public GoodsReceiptSeeder(GoodsReceiptPosting posting) {
        this.posting = posting;
    }

    @Override
    public int order() {
        return 350;
    }

    @Override
    public String name() {
        return "goods-receipts";
    }

    @Override
    public void seed(SeedContext context) {
        SeededPurchaseOrders orders = context.require(SeededPurchaseOrders.class);
        LocalDate today = LocalDate.ofInstant(context.createdAt(), ZoneOffset.UTC);
        for (SeedReceipt r : RECEIPTS) {
            List<UUID> lineIds = orders.lineIds(r.poNumber());
            if (lineIds.size() != r.quantities().size()) {
                throw new IllegalStateException("Seed receipt for " + r.poNumber() + " does not match its lines");
            }
            List<RequestedLine> lines = new ArrayList<>();
            for (int i = 0; i < lineIds.size(); i++) {
                lines.add(new RequestedLine(lineIds.get(i), new BigDecimal(r.quantities().get(i))));
            }
            posting.post(context.workspaceId(), orders.id(r.poNumber()), context.daysAgo(r.receivedDaysAgo()), null,
                    lines, null, context.createdAt(), today);
        }
    }
}
