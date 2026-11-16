package com.finpilot.common.money;

/**
 * Currencies supported by the demo (BD-1): all have two minor units, so amounts are {@code NUMERIC(19,2)} without
 * zero- or three-decimal special cases. Named {@code CurrencyCode} to avoid confusion with {@link java.util.Currency}.
 */
public enum CurrencyCode {
    USD,
    EUR,
    GBP;

    /** Regex for request validation, kept next to the enum so the two cannot drift. */
    public static final String PATTERN = "USD|EUR|GBP";
}
