package com.finpilot.purchaseorder.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository;

/**
 * The purchase-order module's contract for goods receipts (business-workflows §3.3). The receipt module never uses
 * the PO repository or entity; it locks the order through {@link #lockForReceipt} and reports the result through
 * {@link #recordReceipt}, both inside its own transaction. Workspace-scoped like every other access.
 */
@Service
public class PurchaseOrderReceiving {

    private final PurchaseOrderRepository orders;

    public PurchaseOrderReceiving(PurchaseOrderRepository orders) {
        this.orders = orders;
    }

    /**
     * Locks the order row ({@code SELECT … FOR UPDATE}) until the caller's transaction ends, so two receipts for
     * the same order run one after the other and the second sees the first one's quantities. Empty when the order
     * does not exist in this workspace.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReceivableOrder> lockForReceipt(UUID workspaceId, UUID purchaseOrderId) {
        return orders.findForUpdateByWorkspaceIdAndId(workspaceId, purchaseOrderId).map(PurchaseOrderReceiving::view);
    }

    /** Read-only view (no lock) for receipt screens and summaries. */
    @Transactional(readOnly = true)
    public Optional<ReceivableOrder> find(UUID workspaceId, UUID purchaseOrderId) {
        return orders.findByWorkspaceIdAndId(workspaceId, purchaseOrderId).map(PurchaseOrderReceiving::view);
    }

    /**
     * Updates the order status after a receipt (WF-14). The caller must hold the lock from {@link #lockForReceipt}
     * in the same transaction. Returns the status change, or empty when the status stayed the same.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StatusChange> recordReceipt(UUID workspaceId, UUID purchaseOrderId, boolean everyLineFullyReceived,
            UUID actorId, Instant now) {
        PurchaseOrderEntity order = orders.findByWorkspaceIdAndId(workspaceId, purchaseOrderId).orElseThrow();
        PurchaseOrderStatus previous = order.recordReceipt(everyLineFullyReceived, actorId, now);
        if (previous == null) {
            return Optional.empty();
        }
        orders.saveAndFlush(order);
        return Optional.of(new StatusChange(previous, order.getStatus()));
    }

    private static ReceivableOrder view(PurchaseOrderEntity order) {
        return new ReceivableOrder(order.getId(), order.getPoNumber(), order.getStatus(), order.getOrderDate(),
                order.getItems().stream()
                        .map(i -> new ReceivableLine(i.getId(), i.getLineNumber(), i.getDescription(),
                                i.getUnitOfMeasure(), i.getQuantity()))
                        .toList());
    }

    public record ReceivableOrder(UUID id, String poNumber, PurchaseOrderStatus status, LocalDate orderDate,
            List<ReceivableLine> lines) {

        /** Receipts are accepted only while the order is issued or partially received (WF-20). */
        public boolean acceptsReceipts() {
            return status == PurchaseOrderStatus.ISSUED || status == PurchaseOrderStatus.PARTIALLY_RECEIVED;
        }
    }

    public record ReceivableLine(UUID id, int lineNumber, String description, String unitOfMeasure,
            BigDecimal quantityOrdered) {
    }

    public record StatusChange(PurchaseOrderStatus from, PurchaseOrderStatus to) {
    }
}
