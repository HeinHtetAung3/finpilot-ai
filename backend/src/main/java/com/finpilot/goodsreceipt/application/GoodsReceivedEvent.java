package com.finpilot.goodsreceipt.application;

import java.util.UUID;

/**
 * Published inside the posting transaction after a receipt was posted on a purchase order. Listeners run in the same
 * transaction (e.g. drafts billing that order get {@code match_status = OUTDATED}, WF-24).
 */
public record GoodsReceivedEvent(UUID workspaceId, UUID purchaseOrderId) {
}
