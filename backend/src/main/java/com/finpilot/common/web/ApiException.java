package com.finpilot.common.web;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final List<GlobalExceptionHandler.FieldViolation> errors;
    private final Map<String, Object> properties;

    public ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, null, List.of(), Map.of());
    }

    private ApiException(HttpStatus status, String code, String detail, Duration retryAfter,
            List<GlobalExceptionHandler.FieldViolation> errors, Map<String, Object> properties) {
        super(detail);
        this.status = Objects.requireNonNull(status);
        this.code = Objects.requireNonNull(code);
        this.retryAfter = retryAfter;
        this.errors = List.copyOf(errors);
        this.properties = Map.copyOf(properties);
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
                "Too many requests. Please try again later.", retryAfter, List.of(), Map.of());
    }

    /**
     * Same error with field-level details, rendered as {@code errors: [{field, message}]} like validation errors,
     * e.g. which receipt lines would exceed the ordered quantity.
     */
    public ApiException withErrors(List<GlobalExceptionHandler.FieldViolation> fieldErrors) {
        return new ApiException(status, code, getMessage(), retryAfter, fieldErrors, properties);
    }

    /**
     * Same error with one extra problem property, e.g. the matching result that blocked a submission. Only for
     * values that belong to the caller's own workspace.
     */
    public ApiException withProperty(String name, Object value) {
        Map<String, Object> merged = new LinkedHashMap<>(properties);
        merged.put(Objects.requireNonNull(name), Objects.requireNonNull(value));
        return new ApiException(status, code, getMessage(), retryAfter, errors, merged);
    }

    public Map<String, Object> properties() {
        return properties;
    }

    public List<GlobalExceptionHandler.FieldViolation> errors() {
        return errors;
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
