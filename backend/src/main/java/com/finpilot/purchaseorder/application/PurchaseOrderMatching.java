package com.finpilot.purchaseorder.application;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository;

/**
 * The purchase-order module's contract for matching (and submission later): the order with its lines, locked
 * {@code FOR UPDATE} for the caller's transaction. Lock order is always <b>purchase order → invoice</b>
 * (database-constraints §5), so matching, receipts and submission never deadlock each other.
 */
@Service
public class PurchaseOrderMatching {

    /** Goods can be billed while the order is issued, (partly) received or short-closed (D-D2). */
    private static final Set<PurchaseOrderStatus> BILLABLE = EnumSet.of(PurchaseOrderStatus.ISSUED,
            PurchaseOrderStatus.PARTIALLY_RECEIVED, PurchaseOrderStatus.RECEIVED, PurchaseOrderStatus.CLOSED);

    private final PurchaseOrderRepository orders;

    public PurchaseOrderMatching(PurchaseOrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<MatchableOrder> lockForMatching(UUID workspaceId, UUID purchaseOrderId) {
        return orders.findForUpdateByWorkspaceIdAndId(workspaceId, purchaseOrderId).map(PurchaseOrderMatching::view);
    }

    private static MatchableOrder view(PurchaseOrderEntity o) {
        return new MatchableOrder(o.getId(), o.getPoNumber(), o.getSupplierId(), o.getCurrency().name(),
                o.getStatus().name(), BILLABLE.contains(o.getStatus()),
                o.getItems().stream()
                        .map(i -> new MatchableLine(i.getId(), i.getLineNumber(), i.getQuantity(), i.getUnitPrice()))
                        .toList());
    }

    public record MatchableOrder(UUID id, String poNumber, UUID supplierId, String currency, String status,
            boolean billable, List<MatchableLine> lines) {
    }

    public record MatchableLine(UUID id, int lineNumber, BigDecimal quantity, BigDecimal unitPrice) {
    }
}
