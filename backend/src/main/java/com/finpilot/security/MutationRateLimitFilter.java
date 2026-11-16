package com.finpilot.security;

import java.io.IOException;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.finpilot.common.ratelimit.FixedWindowRateLimiter;
import com.finpilot.common.web.ProblemResponseWriter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Caps state-changing requests per demo session (docs/security-design.md §11), so one visitor cannot hammer the
 * database. Keyed by the internal session id, which stays the same when the session token rotates.
 * Runs after authentication; anonymous requests are left to the authorization rules.
 */
public class MutationRateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final FixedWindowRateLimiter limiter;

    public MutationRateLimitFilter(FixedWindowRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!SAFE_METHODS.contains(request.getMethod())
                && authentication != null && authentication.getPrincipal() instanceof DemoPrincipal principal) {
            var retryAfter = limiter.tryAcquire(principal.sessionId().toString());
            if (retryAfter.isPresent()) {
                ProblemResponseWriter.write(response, HttpStatus.TOO_MANY_REQUESTS,
                        "Too many requests. Please slow down.", "RATE_LIMITED", retryAfter.get());
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
