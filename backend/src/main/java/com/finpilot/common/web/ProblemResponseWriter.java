package com.finpilot.common.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Writes RFC 9457 problem JSON directly from servlet filters (which run before Spring MVC's exception handling),
 * in the same shape as {@link GlobalExceptionHandler}. All texts are fixed constants — no request data is echoed.
 */
public final class ProblemResponseWriter {

    private ProblemResponseWriter() {
    }

    public static void write(HttpServletResponse response, HttpStatus status, String detail, String code)
            throws IOException {
        write(response, status, detail, code, null);
    }

    public static void write(HttpServletResponse response, HttpStatus status, String detail, String code,
            Duration retryAfter) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        if (retryAfter != null) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfter.toSeconds())));
        }
        String requestId = RequestIds.current().map(id -> ",\"requestId\":\"" + id + "\"").orElse("");
        response.getWriter().write("""
                {"type":"about:blank","title":"%s","status":%d,"detail":"%s","code":"%s"%s}"""
                .formatted(status.getReasonPhrase(), status.value(), detail, code, requestId));
    }
}
