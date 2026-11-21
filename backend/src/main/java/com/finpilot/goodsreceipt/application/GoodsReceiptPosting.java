package com.finpilot.goodsreceipt.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.Money;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.GlobalExceptionHandler.FieldViolation;
import com.finpilot.goodsreceipt.application.GoodsReceiptViews.RequestedLine;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptEntity;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository.ReceivedQuantity;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving.ReceivableLine;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving.ReceivableOrder;
import com.finpilot.purchaseorder.application.PurchaseOrderReceiving.StatusChange;

/**
 * Posts a receipt against a purchase order (WF-20..WF-22), shared by the API and the seed data. Runs in the caller's
 * transaction:
 * <ol>
 *   <li>lock the PO row (a concurrent receipt for the same order waits here);</li>
 *   <li>check the order accepts receipts and every line belongs to it;</li>
 *   <li>re-sum what was already received — now stable under the lock — and reject any over-receipt as a whole;</li>
 *   <li>insert the receipt and update the PO status in the same transaction.</li>
 * </ol>
 * Authorization, idempotency and audit are the caller's job.
 */
@Component
public class GoodsReceiptPosting {

    private final GoodsReceiptRepository receipts;
    private final PurchaseOrderReceiving orders;
    private final WorkspaceSequenceService sequences;
    private final ApplicationEventPublisher events;

    public GoodsReceiptPosting(GoodsReceiptRepository receipts, PurchaseOrderReceiving orders,
            WorkspaceSequenceService sequences, ApplicationEventPublisher events) {
        this.receipts = receipts;
        this.orders = orders;
        this.sequences = sequences;
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Posted post(UUID workspaceId, UUID purchaseOrderId, LocalDate receivedDate, String notes,
            List<RequestedLine> lines, UUID actorId, Instant now, LocalDate latestAllowedDate) {
        ReceivableOrder order = orders.lockForReceipt(workspaceId, purchaseOrderId)
                .orElseThrow(() -> ApiException.notFound("Purchase order"));
        if (!order.acceptsReceipts()) {
            throw ApiException.conflict("INVALID_STATE",
                    "Goods can only be received against an issued or partially received purchase order.");
        }
        if (receivedDate.isAfter(latestAllowedDate) || receivedDate.isBefore(order.orderDate())) {
            throw ApiException.unprocessable("INVALID_RECEIVED_DATE",
                    "The received date cannot be before the order date (" + order.orderDate()
                            + ") or in the future.")
                    .withErrors(List.of(new FieldViolation("receivedDate",
                            "must be between " + order.orderDate() + " and today")));
        }

        Map<UUID, ReceivableLine> poLines = order.lines().stream()
                .collect(Collectors.toMap(ReceivableLine::id, Function.identity()));
        List<FieldViolation> unknown = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (!poLines.containsKey(lines.get(i).purchaseOrderItemId())) {
                unknown.add(new FieldViolation("lines[" + i + "].purchaseOrderItemId",
                        "is not a line of " + order.poNumber()));
            }
        }
        if (!unknown.isEmpty()) {
            throw ApiException.unprocessable("REFERENCE_NOT_FOUND",
                    "Every receipt line must refer to a line of " + order.poNumber() + ".").withErrors(unknown);
        }

        Map<UUID, BigDecimal> alreadyReceived = receivedByLine(workspaceId, purchaseOrderId);
        List<FieldViolation> over = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            RequestedLine requested = lines.get(i);
            ReceivableLine poLine = poLines.get(requested.purchaseOrderItemId());
            BigDecimal received = alreadyReceived.getOrDefault(poLine.id(), BigDecimal.ZERO);
            BigDecimal remaining = poLine.quantityOrdered().subtract(received);
            if (requested.quantity().compareTo(remaining) > 0) {
                over.add(new FieldViolation("lines[" + i + "].quantity",
                        "PO line " + poLine.lineNumber() + ": " + Money.formatQuantity(received) + " of "
                                + Money.formatQuantity(poLine.quantityOrdered()) + " " + poLine.unitOfMeasure()
                                + " already received; at most " + Money.formatQuantity(remaining)
                                + " more can be received."));
            }
        }
        if (!over.isEmpty()) {
            throw ApiException.unprocessable("OVER_RECEIPT",
                    "The receipt would exceed the ordered quantity; nothing was posted.").withErrors(over);
        }

        String number = sequences.nextNumber(workspaceId, DocumentSequence.GOODS_RECEIPT);
        GoodsReceiptEntity receipt = GoodsReceiptEntity.post(workspaceId, purchaseOrderId, number, receivedDate,
                notes, actorId, now);
        lines.forEach(line -> receipt.addLine(line.purchaseOrderItemId(), line.quantity()));
        GoodsReceiptEntity saved = receipts.saveAndFlush(receipt);

        lines.forEach(line -> alreadyReceived.merge(line.purchaseOrderItemId(), line.quantity(), BigDecimal::add));
        boolean everyLineFullyReceived = order.lines().stream().allMatch(l ->
                alreadyReceived.getOrDefault(l.id(), BigDecimal.ZERO).compareTo(l.quantityOrdered()) >= 0);
        Optional<StatusChange> statusChange = orders.recordReceipt(workspaceId, purchaseOrderId,
                everyLineFullyReceived, actorId, now);
        events.publishEvent(new GoodsReceivedEvent(workspaceId, purchaseOrderId));
        return new Posted(saved, order, statusChange);
    }

    Map<UUID, BigDecimal> receivedByLine(UUID workspaceId, UUID purchaseOrderId) {
        return receipts.sumReceivedByWorkspaceIdAndPurchaseOrderId(workspaceId, purchaseOrderId).stream()
                .collect(Collectors.toMap(ReceivedQuantity::getPurchaseOrderItemId, ReceivedQuantity::getReceived,
                        BigDecimal::add, HashMap::new));
    }

    public record Posted(GoodsReceiptEntity receipt, ReceivableOrder order, Optional<StatusChange> statusChange) {
    }
}
