package com.finpilot.security;

import java.io.IOException;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import com.finpilot.common.web.ProblemResponseWriter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Third CSRF layer (docs/security-design.md §4): browsers send {@code Sec-Fetch-Site} on every request, and an
 * attacker's page cannot forge it. State-changing API calls must come from our own origin.
 *
 * <ul>
 *   <li>{@code same-origin} / {@code none} (user-initiated) → allowed.</li>
 *   <li>{@code cross-site} → rejected. {@code same-site} (a sibling subdomain) is rejected too: the SPA and API are
 *       served from one origin, so a legitimate call is never merely "same-site".</li>
 *   <li>Header missing (older browsers, non-browser clients) → allowed; SameSite cookies and the CSRF token still
 *       apply.</li>
 * </ul>
 */
public class FetchMetadataFilter extends OncePerRequestFilter {

    static final String HEADER = "Sec-Fetch-Site";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> REJECTED_SITES = Set.of("cross-site", "same-site");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String site = request.getHeader(HEADER);
        if (!SAFE_METHODS.contains(request.getMethod()) && site != null && REJECTED_SITES.contains(site)) {
            ProblemResponseWriter.write(response, HttpStatus.FORBIDDEN,
                    "Cross-site requests are not allowed.", "CROSS_SITE_REQUEST");
            return;
        }
        chain.doFilter(request, response);
    }
}
