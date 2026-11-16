package com.finpilot.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

import com.finpilot.security.CsrfTokenService;
import com.finpilot.security.SecurityConfig;
import com.finpilot.security.SessionCookieService;
import com.finpilot.security.SessionTokenService;

/**
 * Loads the real security filter chain into {@code @WebMvcTest} slices (no database).
 * Tests provide a {@code Clock} and a mocked {@code SessionPrincipalResolver} ({@code @MockitoBean}).
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, SessionCookieService.class, SessionTokenService.class, CsrfTokenService.class})
public class WebSecurityTestConfig {
}
