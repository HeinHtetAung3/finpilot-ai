package com.finpilot.goodsreceipt.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.idempotency.IdempotencyService;
import com.finpilot.common.idempotency.IdempotencyService.IdempotentResult;
import com.finpilot.common.web.ApiException;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.Detail;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.Line;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.LineProgress;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.OrderReceiving;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.OrderRef;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.RequestedLine;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.Summary;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptEntity;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository.ReceiptLineCount;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving.ReceivableLine;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving.ReceivableOrder;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;

/**
 * Goods receipts (BR-05, business-workflows §3.3). Workspace from the principal on every call. Posting needs
 * AP_CLERK, an {@code Idempotency-Key} (a double-submitted receipt would double the received quantity) and is
 * audited in the same transaction.
 */
@Service
public class GoodsReceiptService {

    /** A visitor ahead of UTC may legitimately pick "today" in their time zone. */
    private static final int TIME_ZONE_TOLERANCE_DAYS = 1;
    private static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);
    private static final LocalDate LATEST = LocalDate.of(9999, 12, 31);

    private final GoodsReceiptRepository receipts;
    private final GoodsReceiptPosting posting;
    private final PurchaseOrderReceiving orders;
    private final IdempotencyService idempotency;
    private final AuditService audit;
    private final Clock clock;

    public GoodsReceiptService(GoodsReceiptRepository receipts, GoodsReceiptPosting posting,
            PurchaseOrderReceiving orders, IdempotencyService idempotency, AuditService audit, Clock clock) {
        this.receipts = receipts;
        this.posting = posting;
        this.orders = orders;
        this.idempotency = idempotency;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Posts a receipt, or replays the stored response when the same request is retried with the same key.
     *
     * @param requestFingerprint method, path and canonical body (see {@link IdempotencyService})
     */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public IdempotentResult<Detail> post(DemoPrincipal principal, UUID purchaseOrderId, LocalDate receivedDate,
            String notes, List<RequestedLine> lines, String idempotencyKey, String requestFingerprint) {
        UUID workspace = principal.workspaceId();
        return idempotency.execute(workspace, idempotencyKey, requestFingerprint, HttpStatus.CREATED.value(),
                Detail.class, () -> {
                    var now = clock.instant();
                    LocalDate latest = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(TIME_ZONE_TOLERANCE_DAYS);
                    GoodsReceiptPosting.Posted posted = posting.post(workspace, purchaseOrderId, receivedDate, notes,
                            lines, principal.actorId(), now, latest);
                    GoodsReceiptEntity receipt = posted.receipt();
                    AuditEvent.Builder event = AuditEvent.of("GOODS_RECEIVED", "GOODS_RECEIPT")
                            .entity(receipt.getId(), receipt.getReceiptNumber())
                            .summary("Goods receipt " + receipt.getReceiptNumber() + " posted for "
                                    + posted.order().poNumber() + " (" + lines.size() + " line"
                                    + (lines.size() == 1 ? "" : "s") + ")");
                    posted.statusChange().ifPresent(change ->
                            event.change("purchaseOrderStatus", change.from(), change.to()));
                    audit.record(AuditActor.of(principal), event.build());
                    return detail(receipt, posted.order());
                });
    }

    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID id) {
        GoodsReceiptEntity receipt = receipts.findByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Goods receipt"));
        ReceivableOrder order = orders.find(principal.workspaceId(), receipt.getPurchaseOrderId()).orElseThrow();
        return detail(receipt, order);
    }

    /** All receipts of the workspace, optionally for one order and a received-date range. */
    @Transactional(readOnly = true)
    public Page<Summary> list(DemoPrincipal principal, UUID purchaseOrderId, LocalDate from, LocalDate to,
            Pageable pageable) {
        UUID workspace = principal.workspaceId();
        LocalDate start = from == null ? EARLIEST : from;
        LocalDate end = to == null ? LATEST : to;
        Page<GoodsReceiptEntity> page = purchaseOrderId == null
                ? receipts.findByWorkspaceIdAndReceivedDateBetween(workspace, start, end, pageable)
                : receipts.findByWorkspaceIdAndPurchaseOrderIdAndReceivedDateBetween(workspace, purchaseOrderId,
                        start, end, pageable);
        Map<UUID, Long> lineCounts = lineCounts(workspace, page.getContent());
        Map<UUID, String> poNumbers = page.getContent().stream()
                .map(GoodsReceiptEntity::getPurchaseOrderId).distinct()
                .collect(Collectors.toMap(Function.identity(),
                        poId -> orders.find(workspace, poId).map(ReceivableOrder::poNumber).orElse("")));
        return page.map(r -> summary(r, poNumbers.get(r.getPurchaseOrderId()), lineCounts));
    }

    /** Per-line progress and receipts of one order (WF-14); 404 for orders of other workspaces. */
    @Transactional(readOnly = true)
    public OrderReceiving forOrder(DemoPrincipal principal, UUID purchaseOrderId) {
        UUID workspace = principal.workspaceId();
        ReceivableOrder order = orders.find(workspace, purchaseOrderId)
                .orElseThrow(() -> ApiException.notFound("Purchase order"));
        Map<UUID, BigDecimal> received = posting.receivedByLine(workspace, purchaseOrderId);
        List<LineProgress> lines = order.lines().stream()
                .sorted(Comparator.comparingInt(ReceivableLine::lineNumber))
                .map(l -> {
                    BigDecimal got = received.getOrDefault(l.id(), BigDecimal.ZERO);
                    return new LineProgress(l.id(), l.lineNumber(), l.description(), l.unitOfMeasure(),
                            l.quantityOrdered(), got, l.quantityOrdered().subtract(got).max(BigDecimal.ZERO));
                })
                .toList();
        List<GoodsReceiptEntity> orderReceipts =
                receipts.findByWorkspaceIdAndPurchaseOrderIdOrderByReceiptNumberAsc(workspace, purchaseOrderId);
        Map<UUID, Long> lineCounts = lineCounts(workspace, orderReceipts);
        return new OrderReceiving(order.id(), order.poNumber(), order.status(), lines,
                orderReceipts.stream().map(r -> summary(r, order.poNumber(), lineCounts)).toList());
    }

    private Map<UUID, Long> lineCounts(UUID workspace, List<GoodsReceiptEntity> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        return receipts.countLinesByWorkspaceIdAndReceiptIds(workspace,
                        list.stream().map(GoodsReceiptEntity::getId).toList()).stream()
                .collect(Collectors.toMap(ReceiptLineCount::getGoodsReceiptId, ReceiptLineCount::getLineCount));
    }

    private static Summary summary(GoodsReceiptEntity r, String poNumber, Map<UUID, Long> lineCounts) {
        return new Summary(r.getId(), r.getReceiptNumber(), new OrderRef(r.getPurchaseOrderId(), poNumber),
                r.getReceivedDate(), lineCounts.getOrDefault(r.getId(), 0L), r.getCreatedAt());
    }

    private static Detail detail(GoodsReceiptEntity receipt, ReceivableOrder order) {
        Map<UUID, ReceivableLine> poLines = order.lines().stream()
                .collect(Collectors.toMap(ReceivableLine::id, Function.identity()));
        List<Line> lines = receipt.getItems().stream()
                .map(i -> {
                    ReceivableLine po = poLines.get(i.getPurchaseOrderItemId());
                    return new Line(i.getId(), i.getPurchaseOrderItemId(), po.lineNumber(), po.description(),
                            po.unitOfMeasure(), i.getQuantityReceived());
                })
                .sorted(Comparator.comparingInt(Line::lineNumber))
                .toList();
        return new Detail(receipt.getId(), receipt.getReceiptNumber(), new OrderRef(order.id(), order.poNumber()),
                receipt.getReceivedDate(), receipt.getNotes(), lines, receipt.getCreatedAt());
    }
}
