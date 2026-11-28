package com.finpilot.security;

import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.finpilot.common.ratelimit.FixedWindowRateLimiter;
import com.finpilot.config.DemoProperties;

/**
 * Security filter chain (Phase 2, slices 1–2). See docs/security-design.md.
 *
 * <ul>
 *   <li><b>Public:</b> health, ping, and {@code POST /api/v1/demo/sessions} (start a demo).</li>
 *   <li><b>Authenticated:</b> everything else under {@code /api/v1} — via the demo session cookie.</li>
 *   <li><b>Denied:</b> anything not listed (deny by default).</li>
 *   <li><b>CSRF:</b> session-bound HMAC token in {@code X-CSRF-Token} on every state-changing request, except
 *       starting a demo (there is no session yet).</li>
 *   <li><b>Fetch Metadata:</b> cross-site state-changing requests are rejected before CSRF checks.</li>
 *   <li><b>Rate limit:</b> state-changing requests per session per minute.</li>
 *   <li><b>Method security:</b> {@code @PreAuthorize(Roles.AP_CLERK)} / {@code Roles.APPROVER} on services.</li>
 *   <li>No HttpSession, form login, HTTP Basic or default user: the database session row is the only state.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DemoProperties.class)
@EnableMethodSecurity
public class SecurityConfig {

    static final String START_DEMO_PATH = "/api/v1/demo/sessions";
    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
    /**
     * The React app (Phase 11). No inline or external scripts; inline styles only as {@code style} attributes (React
     * sets widths and positions that way); document previews are framed from this site; nothing frames the app.
     */
    static final String APP_CSP = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "style-src-attr 'unsafe-inline'; img-src 'self' data:; font-src 'self'; connect-src 'self'; "
            + "frame-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";
    /** GET or HEAD of anything outside {@code /api/} and {@code /actuator}: the app's pages and files. */
    static final RequestMatcher APP_PAGES = request -> {
        String method = request.getMethod();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return ("GET".equals(method) || "HEAD".equals(method)) && !path.startsWith("/api/")
                && !path.equals("/api") && !path.startsWith("/actuator") && !path.equals("/error");
    };
    static final RequestMatcher DOCUMENT_PREVIEW = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults()
                    .matcher(HttpMethod.GET, "/api/v1/invoices/*/documents/*/preview"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/extractions/*/preview"));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SessionCookieService cookies,
            SessionTokenService tokens, CsrfTokenService csrfTokens, SessionPrincipalResolver resolver,
            DemoProperties properties, Clock clock) throws Exception {
        ProblemDetailsSecurityHandler problemHandler = new ProblemDetailsSecurityHandler();
        DemoSessionAuthenticationFilter sessionFilter = new DemoSessionAuthenticationFilter(cookies, resolver);
        MutationRateLimitFilter mutationLimit = new MutationRateLimitFilter(
                new FixedWindowRateLimiter(properties.mutationLimitPerMinute(), Duration.ofMinutes(1), clock));

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/system/ping").permitAll()
                        .requestMatchers(HttpMethod.POST, START_DEMO_PATH).permitAll()
                        // Spring Boot's error page must be reachable so error responses render as JSON.
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/v1/**").authenticated()
                        // The React app's pages and files (SinglePageAppConfig): public, read-only, no data in them.
                        .requestMatchers(APP_PAGES).permitAll()
                        .anyRequest().denyAll())
                // Order: Fetch Metadata → CSRF → session authentication → per-session mutation limit.
                .addFilterBefore(new FetchMetadataFilter(), CsrfFilter.class)
                .addFilterBefore(sessionFilter, AnonymousAuthenticationFilter.class)
                .addFilterAfter(mutationLimit, DemoSessionAuthenticationFilter.class)
                .csrf(csrf -> csrf
                        .csrfTokenRepository(new SessionCsrfTokenRepository(cookies, tokens, csrfTokens))
                        // Plain (unmasked) token comparison; the SPA receives the token in JSON, not in HTML.
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers(
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, START_DEMO_PATH)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                // Nothing may be framed, except document previews by this site itself (security-design §10).
                .headers(headers -> headers
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::disable)
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(DOCUMENT_PREVIEW,
                                new XFrameOptionsHeaderWriter(XFrameOptionsMode.SAMEORIGIN)))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                new NegatedRequestMatcher(DOCUMENT_PREVIEW),
                                new XFrameOptionsHeaderWriter(XFrameOptionsMode.DENY)))
                        // Defence in depth for an API that only returns JSON (security review, Phase 10): nothing it
                        // returns may run scripts, load anything or be framed. Previews set their own sandbox policy.
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                new AndRequestMatcher(new NegatedRequestMatcher(DOCUMENT_PREVIEW),
                                        new NegatedRequestMatcher(APP_PAGES)),
                                new StaticHeadersWriter("Content-Security-Policy", API_CSP)))
                        // The app itself: only this site's scripts, styles, fonts, images, API and preview frames.
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(APP_PAGES,
                                new StaticHeadersWriter("Content-Security-Policy", APP_CSP)))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=(), usb=()"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Opener-Policy", "same-origin"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Resource-Policy", "same-origin")));
        return http.build();
    }
}
