package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class FetchMetadataFilterTest {

    private final FetchMetadataFilter filter = new FetchMetadataFilter();

    @ParameterizedTest(name = "{0} with Sec-Fetch-Site={1} → {2}")
    @CsvSource(nullValues = "MISSING", value = {
            "POST,   cross-site,  403",
            "PUT,    same-site,   403",
            "DELETE, cross-site,  403",
            "POST,   same-origin, 200",
            "POST,   none,        200",
            "POST,   MISSING,     200",
            "GET,    cross-site,  200",
    })
    void rejectsOnlyStateChangingCrossOriginRequests(String method, String site, int expectedStatus)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/demo/session");
        if (site != null) {
            request.addHeader("Sec-Fetch-Site", site);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(expectedStatus);
        if (expectedStatus == 403) {
            assertThat(chain.getRequest()).as("request must not reach the application").isNull();
            assertThat(response.getContentAsString()).contains("\"code\":\"CROSS_SITE_REQUEST\"");
        }
        else {
            assertThat(chain.getRequest()).isNotNull();
        }
    }
}
