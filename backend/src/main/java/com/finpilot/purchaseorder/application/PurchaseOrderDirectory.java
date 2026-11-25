package com.finpilot.purchaseorder.application;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderItemEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository;

/**
 * The purchase-order module's public read API for invoices (and matching later), like {@code SupplierDirectory}:
 * a narrow, workspace-scoped contract, so other modules never touch PO entities or the repository.
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderDirectory {

    private final PurchaseOrderRepository orders;

    public PurchaseOrderDirectory(PurchaseOrderRepository orders) {
        this.orders = orders;
    }

    /** An order of {@code workspaceId}, or empty when it does not exist <em>in that workspace</em>. */
    public Optional<OrderSummary> find(UUID workspaceId, UUID purchaseOrderId) {
        return orders.findByWorkspaceIdAndId(workspaceId, purchaseOrderId).map(PurchaseOrderDirectory::summary);
    }

    /** Summaries by id for display (ids from other workspaces are silently absent). */
    public Map<UUID, OrderSummary> findAll(UUID workspaceId, Collection<UUID> purchaseOrderIds) {
        if (purchaseOrderIds.isEmpty()) {
            return Map.of();
        }
        return orders.findByWorkspaceIdAndIdIn(workspaceId, purchaseOrderIds).stream()
                .map(PurchaseOrderDirectory::summary)
                .collect(Collectors.toMap(OrderSummary::id, Function.identity()));
    }

    /** PO lines by id (ids from other workspaces are silently absent). */
    public Map<UUID, OrderLine> findLines(UUID workspaceId, Collection<UUID> purchaseOrderItemIds) {
        if (purchaseOrderItemIds.isEmpty()) {
            return Map.of();
        }
        return orders.findItemsByWorkspaceIdAndIdIn(workspaceId, purchaseOrderItemIds).stream()
                .map(PurchaseOrderDirectory::line)
                .collect(Collectors.toMap(OrderLine::id, Function.identity()));
    }

    /** Whether an order with exactly this number (any case) exists in the workspace. */
    public boolean existsNumbered(UUID workspaceId, String poNumber) {
        return orders.existsByWorkspaceIdAndPoNumberIgnoreCase(workspaceId, poNumber);
    }

    private static OrderSummary summary(PurchaseOrderEntity o) {
        return new OrderSummary(o.getId(), o.getPoNumber(), o.getSupplierId(), o.getCurrency(), o.getStatus());
    }

    private static OrderLine line(PurchaseOrderItemEntity i) {
        return new OrderLine(i.getId(), i.getPurchaseOrderId(), i.getLineNumber(), i.getDescription());
    }

    public record OrderSummary(UUID id, String poNumber, UUID supplierId, CurrencyCode currency,
            PurchaseOrderStatus status) {
    }

    public record OrderLine(UUID id, UUID purchaseOrderId, int lineNumber, String description) {
    }
}
