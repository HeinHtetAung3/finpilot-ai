package com.finpilot.common.web;

import java.time.Duration;
import java.util.Objects;

import org.springframework.http.HttpStatus;

/**
 * An expected, client-facing error with a stable machine-readable {@code code}
 * (see docs/api-design.md §2.5). Rendered by {@link GlobalExceptionHandler} as RFC 9457 problem JSON.
 * The {@code detail} must never contain secrets or another workspace's data.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Duration retryAfter;

    public ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, null);
    }

    private ApiException(HttpStatus status, String code, String detail, Duration retryAfter) {
        super(detail);
        this.status = Objects.requireNonNull(status);
        this.code = Objects.requireNonNull(code);
        this.retryAfter = retryAfter;
    }

    /** 404 is used for both "does not exist" and "belongs to another workspace" — indistinguishable on purpose. */
    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " was not found.");
    }

    /** 409: the request conflicts with the current state (invalid transition, duplicate key, ...). */
    public static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, code, detail);
    }

    /** 422: syntactically valid, but breaks a business rule that needs database state to check. */
    public static ApiException unprocessable(String code, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code, detail);
    }

    public static ApiException rateLimited(Duration retryAfter) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                "Too many requests. Please try again later.", retryAfter);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    /** Seconds for the {@code Retry-After} header, or {@code null}. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
