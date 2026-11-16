package com.finpilot.security;

import java.io.IOException;

import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Authenticates a request from the demo session cookie. On success the {@link DemoPrincipal} (with the
 * server-resolved workspace and identity) is placed in the security context for this request only — the app is
 * stateless between requests; the database session row is the single source of truth.
 *
 * <p>An invalid or missing cookie simply leaves the request anonymous; protected endpoints then return 401.
 * Not registered as a bean (it is added to the security chain explicitly) so it never runs twice.
 */
public class DemoSessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionCookieService cookies;
    private final SessionPrincipalResolver resolver;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

    public DemoSessionAuthenticationFilter(SessionCookieService cookies, SessionPrincipalResolver resolver) {
        this.cookies = cookies;
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        cookies.readToken(request)
                .flatMap(resolver::resolve)
                .ifPresent(principal -> {
                    SecurityContext context = contextHolder.createEmptyContext();
                    context.setAuthentication(new DemoAuthentication(principal));
                    contextHolder.setContext(context);
                });
        try {
            chain.doFilter(request, response);
        }
        finally {
            contextHolder.clearContext();
        }
    }
}
