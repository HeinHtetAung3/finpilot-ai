package com.finpilot.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;

/**
 * Monetary rules shared by every module (business-workflows §4.1, BD-1..BD-3).
 *
 * <ul>
 *   <li>Quantities: 3 decimals. Unit prices: 4 decimals. Amounts: 2 decimals.</li>
 *   <li>Line amount = {@code round(quantity × unitPrice, 2, HALF_UP)} — the same rule PostgreSQL's {@code round()}
 *       applies for positive values, which {@code ck_purchase_order_items_line_amount} enforces in the database.</li>
 *   <li>Always {@link BigDecimal}; compare with {@code compareTo}, never {@code equals} (which also compares scale).</li>
 *   <li>JSON uses strings with a fixed scale ({@code "1250.00"}) so JavaScript never sees a binary float.</li>
 * </ul>
 */
public final class Money {

    public static final int QUANTITY_SCALE = 3;
    public static final int UNIT_PRICE_SCALE = 4;
    public static final int AMOUNT_SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private Money() {
    }

    public static BigDecimal lineAmount(BigDecimal quantity, BigDecimal unitPrice) {
        return quantity.multiply(unitPrice).setScale(AMOUNT_SCALE, ROUNDING);
    }

    public static BigDecimal sum(Collection<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(AMOUNT_SCALE, ROUNDING);
    }

    public static String formatAmount(BigDecimal amount) {
        return amount.setScale(AMOUNT_SCALE, ROUNDING).toPlainString();
    }

    public static String formatQuantity(BigDecimal quantity) {
        return quantity.setScale(QUANTITY_SCALE, ROUNDING).toPlainString();
    }

    public static String formatUnitPrice(BigDecimal unitPrice) {
        return unitPrice.setScale(UNIT_PRICE_SCALE, ROUNDING).toPlainString();
    }
}
