package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.finpilot.config.TimeConfig;
import com.finpilot.support.WebSecurityTestConfig;
import com.finpilot.system.api.PingController;

/**
 * Verifies the security policy at the HTTP layer: authentication required, CSRF, headers, no login page.
 */
@WebMvcTest(PingController.class)
@Import({WebSecurityTestConfig.class, TimeConfig.class})
class SecurityConfigTest {

    @MockitoBean
    private SessionPrincipalResolver resolver;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unknownApiEndpointIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/suppliers"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mutatingRequestWithoutCsrfTokenIsRejected() throws Exception {
        // CSRF protection is on by default; a cross-site POST is refused before reaching any controller.
        mockMvc.perform(post("/api/v1/system/ping"))
                .andExpect(status().isForbidden());
    }

    @Test
    void responsesCarrySecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/system/ping"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Cache-Control"));
    }

    @Test
    void noLoginPageIsExposed() throws Exception {
        // /login is just another client route of the React app (which has none): never a server-side login form.
        String body = mockMvc.perform(get("/login")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainIgnoringCase("password").doesNotContainIgnoringCase("<form")
                .doesNotContainIgnoringCase("sign in");
        mockMvc.perform(post("/login").param("username", "x").param("password", "y"))
                .andExpect(status().isForbidden());
    }

    @Test
    void crossSiteStateChangingRequestIsRejectedBeforeCsrf() throws Exception {
        mockMvc.perform(post("/api/v1/demo/sessions").header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CROSS_SITE_REQUEST"));
    }

    @Test
    void everyResponseHasAServerGeneratedRequestIdAlsoInErrors() throws Exception {
        String clientSupplied = "attacker-chosen-id";
        MvcResult result = mockMvc.perform(get("/api/v1/suppliers").header("X-Request-Id", clientSupplied))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"))
                .andReturn();

        String requestId = result.getResponse().getHeader("X-Request-Id");
        assertThat(requestId).isNotNull().isNotEqualTo(clientSupplied);
        assertThat(UUID.fromString(requestId)).isNotNull();
        assertThat(result.getResponse().getContentAsString()).contains("\"requestId\":\"" + requestId + "\"");
    }
}
