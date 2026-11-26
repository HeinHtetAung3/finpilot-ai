package com.finpilot.ai.domain;

import java.util.List;

/** Why a matching run did not match, in plain language: one item per stored discrepancy, in the same order. */
public record Explanation(String summary, List<Item> items) {

    public Explanation {
        items = List.copyOf(items);
    }

    /** {@code code} and {@code invoiceLine} always come from the stored discrepancy, never from a provider. */
    public record Item(String code, Integer invoiceLine, String cause, String nextStep) {
    }
}
