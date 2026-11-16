package com.finpilot.security;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import com.finpilot.common.web.ProblemResponseWriter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Writes 401/403 responses from the security filter chain in the same RFC 9457 shape (with a stable
 * {@code code} and {@code requestId}) as the rest of the API, so the frontend can handle them uniformly.
 */
public class ProblemDetailsSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        ProblemResponseWriter.write(response, HttpStatus.UNAUTHORIZED, "A valid demo session is required.",
                "SESSION_REQUIRED");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        if (ex instanceof CsrfException) {
            ProblemResponseWriter.write(response, HttpStatus.FORBIDDEN, "Missing or invalid CSRF token.",
                    "CSRF_INVALID");
        }
        else {
            ProblemResponseWriter.write(response, HttpStatus.FORBIDDEN,
                    "Your current identity is not allowed to do this.", "FORBIDDEN_ROLE");
        }
    }
}
