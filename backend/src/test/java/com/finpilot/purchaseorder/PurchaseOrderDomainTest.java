package com.finpilot.purchaseorder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.money.Money;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft;
import com.finpilot.purchaseorder.domain.PurchaseOrderDraft.Line;
import com.finpilot.purchaseorder.domain.PurchaseOrderStatus;
import com.finpilot.purchaseorder.persistence.PurchaseOrderEntity;
import com.finpilot.purchaseorder.persistence.PurchaseOrderItemEntity;

/** Money rules and purchase order lifecycle without Spring or a database. */
class PurchaseOrderDomainTest {

    private static final Instant T0 = Instant.parse("2026-03-01T09:00:00Z");
    private final UUID workspace = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();

    private static Line line(String qty, String price) {
        return new Line(null, "Item", new BigDecimal(qty), "ea", new BigDecimal(price));
    }

    private PurchaseOrderDraft draft(Line... lines) {
        return new PurchaseOrderDraft(supplier, CurrencyCode.EUR, LocalDate.of(2026, 3, 1), null, " ", List.of(lines));
    }

    @ParameterizedTest(name = "{0} × {1} = {2}")
    @CsvSource({
            "3, 0.3333, 1.00",        // 0.9999 rounds up
            "1, 0.0050, 0.01",        // HALF_UP: .005 → .01 (HALF_EVEN would give 0.00)
            "2.5, 0.0050, 0.01",      // 0.0125 → 0.01
            "10, 180.0000, 1800.00",
            "0.001, 0.0001, 0.00"})
    void lineAmountRoundsHalfUpToTwoDecimals(String qty, String price, String expected) {
        assertThat(Money.lineAmount(new BigDecimal(qty), new BigDecimal(price))).isEqualTo(expected);
    }

    @Test
    void moneyIsFormattedWithAFixedScale() {
        assertThat(Money.formatAmount(new BigDecimal("1250"))).isEqualTo("1250.00");
        assertThat(Money.formatQuantity(new BigDecimal("10"))).isEqualTo("10.000");
        assertThat(Money.formatUnitPrice(new BigDecimal("24.5"))).isEqualTo("24.5000");
    }

    @Test
    void draftNormalisesInputAndRequiresLines() {
        PurchaseOrderDraft d = draft(line("1", "1"));
        assertThat(d.notes()).isNull();
        assertThat(d.lines().get(0).unitOfMeasure()).isEqualTo("EA");
        assertThatThrownBy(() -> draft()).hasMessageContaining("at least one line");
    }

    @Test
    void newDraftGetsNumberedLinesAndADerivedTotal() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000006",
                draft(line("20", "24.5"), line("10", "12.9")), actor, T0);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getItems()).extracting(PurchaseOrderItemEntity::getLineNumber).containsExactly(1, 2);
        assertThat(order.total()).isEqualTo("619.00");
    }

    @Test
    void replacingADraftKeepsLineIdsByPositionAndReportsChanges() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000006",
                draft(line("1", "10"), line("2", "10"), line("3", "10")), actor, T0);
        UUID firstLineId = order.getItems().get(0).getId();

        Map<String, String[]> changes = order.replaceDraft(draft(line("5", "10"), line("2", "10")), actor, T0);

        assertThat(order.getItems()).hasSize(2);
        assertThat(order.getItems().get(0).getId()).isEqualTo(firstLineId);
        assertThat(changes).containsOnlyKeys("lines", "totalAmount");
        assertThat(changes.get("lines")).containsExactly("3", "2");
        assertThat(changes.get("totalAmount")).containsExactly("60.00", "70.00");
    }

    @Test
    void replacingADraftWithIdenticalContentChangesNothing() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000006", draft(line("1", "10")),
                actor, T0);

        assertThat(order.replaceDraft(draft(line("1.000", "10.0000")), actor, T0)).isEmpty();
    }

    @Test
    void lifecycleRules() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000006", draft(line("1", "10")),
                actor, T0);
        assertThatThrownBy(() -> order.cancel("Not issued yet, so no", actor, T0))
                .isInstanceOf(IllegalStateException.class);

        order.issue(actor, T0);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.ISSUED);
        assertThatThrownBy(() -> order.replaceDraft(draft(line("2", "10")), actor, T0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> order.issue(actor, T0)).isInstanceOf(IllegalStateException.class);

        order.cancel("  Supplier went out of business  ", actor, T0);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.CANCELLED);
        assertThat(order.getCancelReason()).isEqualTo("Supplier went out of business");
    }

    @Test
    void receiptsDriveTheStatusAndAPartlyReceivedOrderCanBeShortClosed() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000006", draft(line("10", "10")),
                actor, T0);
        assertThatThrownBy(() -> order.recordReceipt(false, actor, T0)).isInstanceOf(IllegalStateException.class);
        order.issue(actor, T0);
        assertThatThrownBy(() -> order.close("Nothing received yet, so no", actor, T0))
                .isInstanceOf(IllegalStateException.class);

        assertThat(order.recordReceipt(false, actor, T0)).isEqualTo(PurchaseOrderStatus.ISSUED);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);
        assertThat(order.recordReceipt(false, actor, T0)).as("no change, no event").isNull();
        assertThatThrownBy(() -> order.cancel("Goods already arrived here", actor, T0))
                .isInstanceOf(IllegalStateException.class);

        order.close("  Remaining pallets will not be delivered  ", actor, T0);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.CLOSED);
        assertThat(order.getCloseReason()).isEqualTo("Remaining pallets will not be delivered");
        assertThat(order.getClosedAt()).isEqualTo(T0);
        assertThatThrownBy(() -> order.recordReceipt(true, actor, T0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aFullReceiptCompletesTheOrder() {
        PurchaseOrderEntity order = PurchaseOrderEntity.createDraft(workspace, "PO-000007", draft(line("1", "10")),
                actor, T0);
        order.issue(actor, T0);

        assertThat(order.recordReceipt(true, actor, T0)).isEqualTo(PurchaseOrderStatus.ISSUED);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.RECEIVED);
        assertThatThrownBy(() -> order.close("Fully received orders stay received", actor, T0))
                .isInstanceOf(IllegalStateException.class);
    }
}
