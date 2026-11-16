package com.finpilot.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Writes 401/403 responses from the security filter chain in the same RFC 9457 shape (with a stable
 * {@code code}) as the rest of the API, so the frontend can handle them uniformly.
 * Bodies are fixed strings — no request data is echoed.
 */
public class ProblemDetailsSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, "Unauthorized", "A valid demo session is required.",
                "SESSION_REQUIRED");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        if (ex instanceof CsrfException) {
            write(response, HttpStatus.FORBIDDEN, "Forbidden", "Missing or invalid CSRF token.", "CSRF_INVALID");
        }
        else {
            write(response, HttpStatus.FORBIDDEN, "Forbidden", "Your current identity is not allowed to do this.",
                    "FORBIDDEN_ROLE");
        }
    }

    private static void write(HttpServletResponse response, HttpStatus status, String title, String detail,
            String code) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("""
                {"type":"about:blank","title":"%s","status":%d,"detail":"%s","code":"%s"}"""
                .formatted(title, status.value(), detail, code));
    }
}
