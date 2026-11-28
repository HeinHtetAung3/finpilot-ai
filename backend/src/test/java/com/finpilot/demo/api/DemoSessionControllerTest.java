package com.finpilot.demo.api;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.finpilot.common.web.ClientAddresses;
import com.finpilot.config.TimeConfig;
import com.finpilot.demo.application.DemoSessionService;
import com.finpilot.demo.application.DemoSessionService.StartedSession;
import com.finpilot.demo.application.SessionSnapshot;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.CsrfTokenService;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.SessionPrincipalResolver;
import com.finpilot.security.SessionTokenService;
import com.finpilot.support.WebSecurityTestConfig;

import jakarta.servlet.http.Cookie;

/**
 * Web layer of the demo session endpoints with the real security chain; the service and the session lookup are
 * Mockito mocks (no database). Verifies cookie attributes, CSRF enforcement and 401 handling.
 */
@WebMvcTest(DemoSessionController.class)
@Import({WebSecurityTestConfig.class, TimeConfig.class, ClientAddresses.class})
class DemoSessionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionTokenService tokens;

    @Autowired
    private CsrfTokenService csrf;

    @MockitoBean
    private SessionPrincipalResolver resolver;

    @MockitoBean
    private DemoSessionService service;

    private String token;
    private DemoPrincipal principal;

    @BeforeEach
    void setUp() {
        token = tokens.issue().token();
        principal = new DemoPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Set.of(DemoRole.AP_CLERK), tokens.hash(token));
        when(resolver.resolve(token)).thenReturn(Optional.of(principal));
    }

    private static SessionSnapshot snapshot(String csrfToken) {
        SessionSnapshot.ActorView clerk = new SessionSnapshot.ActorView(UUID.randomUUID(), "Jordan Lee", "AP Clerk",
                List.of(DemoRole.AP_CLERK));
        Instant now = Instant.parse("2026-01-15T10:00:00Z");
        return new SessionSnapshot(clerk, List.of(clerk), 1, now, now.plusSeconds(14_400), now.plusSeconds(14_400),
                csrfToken);
    }

    @Test
    void startSetsHardenedSessionCookieWithoutRequiringCsrf() throws Exception {
        when(service.start(any(), any())).thenReturn(
                new StartedSession("new-token-value", Instant.now().plusSeconds(3600), snapshot("csrf-1")));

        mockMvc.perform(post("/api/v1/demo/sessions"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Set-Cookie", allOf(
                        containsString("fp_session=new-token-value"),
                        containsString("HttpOnly"),
                        containsString("SameSite=Strict"),
                        containsString("Path=/"),
                        containsString("Max-Age="))))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.actor.displayName").value("Jordan Lee"))
                .andExpect(jsonPath("$.csrfToken").value("csrf-1"))
                .andExpect(jsonPath("$.workspaceId").doesNotExist());
    }

    @Test
    void currentSessionRequiresValidCookie() throws Exception {
        mockMvc.perform(get("/api/v1/demo/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));

        when(service.current(principal)).thenReturn(snapshot("csrf-1"));
        mockMvc.perform(get("/api/v1/demo/session").cookie(new Cookie("fp_session", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actor.roles[0]").value("AP_CLERK"));
    }

    @Test
    void switchActorIsRejectedWithoutValidCsrfToken() throws Exception {
        String body = "{\"actorId\":\"" + UUID.randomUUID() + "\"}";

        mockMvc.perform(put("/api/v1/demo/session/actor").cookie(new Cookie("fp_session", token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        mockMvc.perform(put("/api/v1/demo/session/actor").cookie(new Cookie("fp_session", token))
                        .header("X-CSRF-Token", "forged-value")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        verify(service, never()).switchActor(any(), any());
    }

    @Test
    void switchActorWithValidCsrfTokenRotatesCookie() throws Exception {
        UUID approverId = UUID.randomUUID();
        when(service.switchActor(eq(principal), eq(approverId))).thenReturn(
                new StartedSession("rotated-token", Instant.now().plusSeconds(3600), snapshot("csrf-2")));

        mockMvc.perform(put("/api/v1/demo/session/actor").cookie(new Cookie("fp_session", token))
                        .header("X-CSRF-Token", csrf.tokenFor(tokens.hash(token)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actorId\":\"" + approverId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("fp_session=rotated-token")))
                .andExpect(jsonPath("$.csrfToken").value("csrf-2"));
    }

    @Test
    void switchActorValidatesRequestBody() throws Exception {
        mockMvc.perform(put("/api/v1/demo/session/actor").cookie(new Cookie("fp_session", token))
                        .header("X-CSRF-Token", csrf.tokenFor(tokens.hash(token)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("actorId"));
    }
}
