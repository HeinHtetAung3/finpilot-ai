package com.finpilot.common.web;

import java.util.Locale;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

/**
 * Turns {@code page}, {@code size} and {@code sort=field,asc|desc} query parameters into a {@link Pageable}, with the
 * conventions from docs/api-design.md §2.3: 0-based pages, default size 20, maximum 100, and sorting only by an
 * explicit allow-list of API field names mapped to entity properties (never arbitrary columns).
 */
public final class PageRequests {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PageRequests() {
    }

    /**
     * @param sortableFields API field name → entity property, e.g. {@code "name" → "name"}
     * @param defaultSort    applied when {@code sort} is absent; a stable tie-breaker is always appended
     */
    public static Pageable of(Integer page, Integer size, String sort, Map<String, String> sortableFields,
            Sort defaultSort, String tieBreaker) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0) {
            throw invalid("INVALID_PAGE", "page must be 0 or greater.");
        }
        if (pageSize < 1 || pageSize > MAX_SIZE) {
            throw invalid("INVALID_PAGE", "size must be between 1 and " + MAX_SIZE + ".");
        }
        Sort order = sort == null || sort.isBlank() ? defaultSort : parse(sort, sortableFields);
        return PageRequest.of(pageNumber, pageSize, order.and(Sort.by(tieBreaker)));
    }

    private static Sort parse(String sort, Map<String, String> sortableFields) {
        String[] parts = sort.split(",");
        String property = sortableFields.get(parts[0].trim());
        if (property == null || parts.length > 2) {
            throw invalid("INVALID_SORT", "sort must be one of " + sortableFields.keySet() + " with ,asc or ,desc.");
        }
        String direction = parts.length == 2 ? parts[1].trim().toLowerCase(Locale.ROOT) : "asc";
        return switch (direction) {
            case "asc" -> Sort.by(Sort.Direction.ASC, property);
            case "desc" -> Sort.by(Sort.Direction.DESC, property);
            default -> throw invalid("INVALID_SORT", "sort direction must be asc or desc.");
        };
    }

    private static ApiException invalid(String code, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, detail);
    }
}
