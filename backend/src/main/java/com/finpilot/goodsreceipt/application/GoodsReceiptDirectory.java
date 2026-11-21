package com.finpilot.goodsreceipt.application;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository;
import com.finpilot.goodsreceipt.persistence.GoodsReceiptRepository.ReceivedQuantity;

/** The goods-receipt module's read contract for other modules (matching): cumulative received quantities. */
@Service
@Transactional(readOnly = true)
public class GoodsReceiptDirectory {

    private final GoodsReceiptRepository receipts;

    public GoodsReceiptDirectory(GoodsReceiptRepository receipts) {
        this.receipts = receipts;
    }

    /** Received quantity per PO line id of one order, in {@code workspaceId} (other workspaces: empty). */
    public Map<UUID, BigDecimal> receivedByLine(UUID workspaceId, UUID purchaseOrderId) {
        return receipts.sumReceivedByWorkspaceIdAndPurchaseOrderId(workspaceId, purchaseOrderId).stream()
                .collect(Collectors.toMap(ReceivedQuantity::getPurchaseOrderItemId, ReceivedQuantity::getReceived,
                        BigDecimal::add));
    }
}
