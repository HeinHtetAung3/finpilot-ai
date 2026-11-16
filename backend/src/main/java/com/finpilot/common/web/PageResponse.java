package com.finpilot.common.web;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/**
 * Stable list envelope for every paged endpoint (docs/api-design.md §2.3). Spring's {@code Page} is not serialised
 * directly because its JSON shape is not a stable public contract.
 */
public record PageResponse<T>(List<T> items, PageMeta page) {

    public record PageMeta(int number, int size, long totalElements, int totalPages) {
    }

    public static <S, T> PageResponse<T> from(Page<S> page, Function<S, T> mapper) {
        return new PageResponse<>(page.getContent().stream().map(mapper).toList(),
                new PageMeta(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages()));
    }
}
