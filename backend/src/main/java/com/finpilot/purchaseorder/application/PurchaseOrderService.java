package com.finpilot.purchaseorder.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.money.Money;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.common.web.ApiException;
import com.finpilot.purchaseorder.application.PurchaseOrderViews.Detail;
import com.finpilot.purchaseorder.application.PurchaseOrderViews.Line;
import com.finpilot.purchaseorder.application.PurchaseOrderViews.Summary;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository;
import com.finpilot.purchaseorder.persistence.PurchaseOrderRepository.OrderTotals;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;
import com.finpilot.supplier.application.SupplierDirectory;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/**
 * Purchase orders (BR-04, business-workflows §3.2). Workspace from the principal on every call; changes need
 * AP_CLERK and are audited in the same transaction. Suppliers are read only through {@link SupplierDirectory}.
 */
@Service
public class PurchaseOrderService {

    private final PurchaseOrderRepository orders;
    private final SupplierDirectory suppliers;
    private final WorkspaceSequenceService sequences;
    private final AuditService audit;
    private final Clock clock;

    public PurchaseOrderService(PurchaseOrderRepository orders, SupplierDirectory suppliers,
            WorkspaceSequenceService sequences, AuditService audit, Clock clock) {
        this.orders = orders;
        this.suppliers = suppliers;
        this.sequences = sequences;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Summary> list(DemoPrincipal principal, PurchaseOrderStatus status, UUID supplierId, String query,
            Pageable pageable) {
        UUID workspace = principal.workspaceId();
        Set<PurchaseOrderStatus> statuses = status == null ? EnumSet.allOf(PurchaseOrderStatus.class)
                : EnumSet.of(status);
        String pattern = likePattern(query);
        Page<PurchaseOrderEntity> page = supplierId == null
                ? orders.findByWorkspaceIdFiltered(workspace, statuses, pattern, pageable)
                : orders.findByWorkspaceIdAndSupplierIdFiltered(workspace, supplierId, statuses, pattern, pageable);

        List<UUID> ids = page.getContent().stream().map(PurchaseOrderEntity::getId).toList();
        Map<UUID, OrderTotals> totals = ids.isEmpty() ? Map.of()
                : orders.sumLinesByWorkspaceIdAndOrderIds(workspace, ids).stream()
                        .collect(Collectors.toMap(OrderTotals::getPurchaseOrderId, Function.identity()));
        Map<UUID, SupplierSummary> supplierById = suppliers.findAll(workspace,
                page.getContent().stream().map(PurchaseOrderEntity::getSupplierId).collect(Collectors.toSet()));

        return page.map(o -> {
            OrderTotals t = totals.get(o.getId());
            return new Summary(o.getId(), o.getPoNumber(), supplierById.get(o.getSupplierId()), o.getCurrency(),
                    o.getOrderDate(), o.getExpectedDeliveryDate(), o.getStatus(),
                    t == null ? Money.sum(List.of()) : Money.sum(List.of(t.getTotal())),
                    t == null ? 0 : t.getLineCount(), o.getCreatedAt());
        });
    }

    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID id) {
        return detail(principal, load(principal, id));
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail create(DemoPrincipal principal, PurchaseOrderDraft draft) {
        requireUsableSupplier(principal, draft.supplierId());
        String number = sequences.nextNumber(principal.workspaceId(), DocumentSequence.PURCHASE_ORDER);
        PurchaseOrderEntity order = orders.saveAndFlush(
                PurchaseOrderEntity.createDraft(principal.workspaceId(), number, draft, principal.actorId(), now()));
        audit.record(AuditActor.of(principal), event("PO_CREATED", order)
                .summary("Purchase order " + number + " drafted (" + order.getItems().size() + " lines, "
                        + order.getCurrency() + " " + Money.formatAmount(order.total()) + ")")
                .build());
        return detail(principal, order);
    }

    /** Replaces a draft's header and lines; {@code expectedVersion} protects against lost updates. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail update(DemoPrincipal principal, UUID id, long expectedVersion, PurchaseOrderDraft draft) {
        PurchaseOrderEntity order = load(principal, id);
        requireDraft(order, "Only a draft purchase order can be edited.");
        requireVersion(order, expectedVersion);
        requireUsableSupplier(principal, draft.supplierId());
        Map<String, String[]> changes = order.replaceDraft(draft, principal.actorId(), now());
        if (changes.isEmpty()) {
            return detail(principal, order);
        }
        order = orders.saveAndFlush(order);
        AuditEvent.Builder event = event("PO_UPDATED", order)
                .summary("Purchase order " + order.getPoNumber() + " updated (" + String.join(", ", changes.keySet())
                        + ")");
        changes.forEach((field, fromTo) -> event.change(field, fromTo[0], fromTo[1]));
        audit.record(AuditActor.of(principal), event.build());
        return detail(principal, order);
    }

    /** Discards a draft completely; issued orders are history and can only be cancelled. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public void discardDraft(DemoPrincipal principal, UUID id) {
        PurchaseOrderEntity order = load(principal, id);
        requireDraft(order, "Only a draft purchase order can be discarded; cancel an issued order instead.");
        AuditEvent discarded = event("PO_DRAFT_DISCARDED", order)
                .summary("Draft purchase order " + order.getPoNumber() + " discarded")
                .build();
        orders.deleteByWorkspaceIdAndId(principal.workspaceId(), id);
        audit.record(AuditActor.of(principal), discarded);
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail issue(DemoPrincipal principal, UUID id) {
        PurchaseOrderEntity order = load(principal, id);
        requireDraft(order, "Only a draft purchase order can be issued.");
        requireUsableSupplier(principal, order.getSupplierId());
        order.issue(principal.actorId(), now());
        order = orders.saveAndFlush(order);
        audit.record(AuditActor.of(principal), event("PO_ISSUED", order)
                .summary("Purchase order " + order.getPoNumber() + " issued (" + order.getCurrency() + " "
                        + Money.formatAmount(order.total()) + ")")
                .change("status", PurchaseOrderStatus.DRAFT, PurchaseOrderStatus.ISSUED)
                .build());
        return detail(principal, order);
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail cancel(DemoPrincipal principal, UUID id, String reason) {
        PurchaseOrderEntity order = load(principal, id);
        if (order.getStatus() != PurchaseOrderStatus.ISSUED) {
            throw ApiException.conflict("INVALID_STATE",
                    "Only an issued purchase order without receipts can be cancelled.");
        }
        order.cancel(reason, principal.actorId(), now());
        order = orders.saveAndFlush(order);
        audit.record(AuditActor.of(principal), event("PO_CANCELLED", order)
                .summary("Purchase order " + order.getPoNumber() + " cancelled")
                .change("status", PurchaseOrderStatus.ISSUED, PurchaseOrderStatus.CANCELLED)
                .change("cancelReason", null, order.getCancelReason())
                .build());
        return detail(principal, order);
    }

    /** Short close of a partly received order (D-D2): the open quantity will not be delivered or invoiced. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail close(DemoPrincipal principal, UUID id, String reason) {
        PurchaseOrderEntity order = load(principal, id);
        if (order.getStatus() != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw ApiException.conflict("INVALID_STATE",
                    "Only a partially received purchase order can be closed; cancel an issued order instead.");
        }
        order.close(reason, principal.actorId(), now());
        order = orders.saveAndFlush(order);
        audit.record(AuditActor.of(principal), event("PO_CLOSED", order)
                .summary("Purchase order " + order.getPoNumber() + " closed before full receipt")
                .change("status", PurchaseOrderStatus.PARTIALLY_RECEIVED, PurchaseOrderStatus.CLOSED)
                .change("closeReason", null, order.getCloseReason())
                .build());
        return detail(principal, order);
    }

    // --- helpers ---

    private PurchaseOrderEntity load(DemoPrincipal principal, UUID id) {
        return orders.findByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Purchase order"));
    }

    /** A supplier id from the request must exist in the caller's workspace and be active (WF-03). */
    private SupplierSummary requireUsableSupplier(DemoPrincipal principal, UUID supplierId) {
        SupplierSummary supplier = suppliers.find(principal.workspaceId(), supplierId)
                .orElseThrow(() -> ApiException.unprocessable("REFERENCE_NOT_FOUND",
                        "The selected supplier does not exist in this workspace."));
        if (!supplier.isActive()) {
            throw ApiException.unprocessable("SUPPLIER_INACTIVE",
                    "Supplier " + supplier.supplierCode() + " is inactive; reactivate it or choose another.");
        }
        return supplier;
    }

    private static void requireDraft(PurchaseOrderEntity order, String message) {
        if (order.getStatus() != PurchaseOrderStatus.DRAFT) {
            throw ApiException.conflict("INVALID_STATE", message);
        }
    }

    private static void requireVersion(PurchaseOrderEntity order, long expectedVersion) {
        if (order.getVersion() != expectedVersion) {
            throw ApiException.conflict("VERSION_CONFLICT",
                    "This purchase order was changed by another request. Reload and try again.");
        }
    }

    private Detail detail(DemoPrincipal principal, PurchaseOrderEntity o) {
        SupplierSummary supplier = suppliers.find(principal.workspaceId(), o.getSupplierId()).orElseThrow();
        List<Line> lines = o.getItems().stream()
                .map(i -> new Line(i.getId(), i.getLineNumber(), i.getItemCode(), i.getDescription(),
                        i.getQuantity(), i.getUnitOfMeasure(), i.getUnitPrice(), i.getLineAmount()))
                .toList();
        BigDecimal total = o.total();
        return new Detail(o.getId(), o.getPoNumber(), supplier, o.getCurrency(), o.getOrderDate(),
                o.getExpectedDeliveryDate(), o.getStatus(), o.getNotes(), total, lines, o.getVersion(),
                o.getIssuedAt(), o.getCancelledAt(), o.getCancelReason(), o.getClosedAt(), o.getCloseReason(),
                o.getCreatedAt(), o.getUpdatedAt());
    }

    private static AuditEvent.Builder event(String action, PurchaseOrderEntity order) {
        return AuditEvent.of(action, "PURCHASE_ORDER").entity(order.getId(), order.getPoNumber());
    }

    /** Lower-case LIKE pattern on the PO number with user wildcards escaped ({@code !} is the escape character). */
    static String likePattern(String query) {
        if (query == null || query.isBlank()) {
            return "%";
        }
        return "%" + query.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private Instant now() {
        return clock.instant();
    }
}
