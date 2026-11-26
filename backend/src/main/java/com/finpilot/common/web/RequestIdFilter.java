package com.finpilot.common.web;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Gives every request a server-generated correlation id: in the logging MDC (every log line), in the
 * {@code X-Request-Id} response header, in error bodies and in audit rows. Runs before the security chain so even
 * 401/403 responses carry it.
 *
 * <p>An incoming {@code X-Request-Id} is deliberately ignored: a client-chosen value could inject arbitrary text
 * into logs or collide with another request's id.
 *
 * <p>Each API request ends with one log line (observability, Phase 10): method, route pattern, status and duration,
 * e.g. {@code http.request method=GET route=/api/v1/invoices/{id} status=200 ms=12}. The route pattern is logged
 * instead of the path, so ids and query strings never reach the logs; health probes are not logged.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        MDC.put(RequestIds.MDC_KEY, requestId);
        response.setHeader(RequestIds.HEADER, requestId);
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        }
        finally {
            if (!request.getRequestURI().startsWith("/actuator")) {
                Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                log.info("http.request method={} route={} status={} ms={}", request.getMethod(),
                        route == null ? "-" : route, response.getStatus(), (System.nanoTime() - start) / 1_000_000);
            }
            MDC.remove(RequestIds.MDC_KEY);
        }
    }
}
