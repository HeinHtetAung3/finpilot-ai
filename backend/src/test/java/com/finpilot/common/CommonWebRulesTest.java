package com.finpilot.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import com.finpilot.common.validation.ExampleDomainEmailValidator;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;

/** Shared request rules: paging/sorting parameters and the example-domain e-mail constraint. */
class CommonWebRulesTest {

    private static final Map<String, String> SORTABLE = Map.of("name", "name", "createdAt", "createdAt");

    @Test
    void pagingDefaultsAndAlwaysAddsATieBreaker() {
        Pageable pageable = PageRequests.of(null, null, null, SORTABLE, Sort.by("name"), "id");

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort()).containsExactly(Sort.Order.asc("name"), Sort.Order.asc("id"));
    }

    @Test
    void sortIsMappedThroughTheAllowList() {
        assertThat(PageRequests.of(1, 50, "createdAt,desc", SORTABLE, Sort.by("name"), "id").getSort())
                .startsWith(Sort.Order.desc("createdAt"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0|101|name|INVALID_PAGE",
            "-1|20|name|INVALID_PAGE",
            "0|20|contactEmail|INVALID_SORT",
            "0|20|name,sideways|INVALID_SORT",
            "0|20|name,asc,extra|INVALID_SORT"})
    void invalidPagingIsRejectedWithACode(int page, int size, String sort, String code) {
        assertThatThrownBy(() -> PageRequests.of(page, size, sort, SORTABLE, Sort.by("name"), "id"))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo(code));
    }

    @ParameterizedTest
    @CsvSource({
            "ap@example.com, true",
            "billing@northwind.example.com, true",
            "ops@supplier.test, true",
            "x@example.net, true",
            "jane.doe@gmail.com, false",
            "ap@example.com.evil.io, false",
            "not-an-email, false"})
    void emailMustUseAReservedExampleDomain(String email, boolean valid) {
        assertThat(new ExampleDomainEmailValidator().isValid(email, null)).isEqualTo(valid);
    }

    @Test
    void absentEmailIsValid() {
        assertThat(new ExampleDomainEmailValidator().isValid(null, null)).isTrue();
    }
}
