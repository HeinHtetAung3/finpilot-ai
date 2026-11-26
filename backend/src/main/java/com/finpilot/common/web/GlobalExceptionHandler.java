package com.finpilot.common.web;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Single place that turns exceptions into consistent RFC 9457 {@link ProblemDetail} JSON
 * (docs/api-design.md §2.5). Every problem carries a stable machine-readable {@code code} and the request's
 * {@code requestId} for support/log correlation.
 *
 * <ul>
 *   <li>Spring MVC framework errors (bad JSON, unknown property, wrong method, ...) come from the base class and
 *       are enriched in {@link #handleExceptionInternal}.</li>
 *   <li>Validation errors list field names and messages — never rejected values.</li>
 *   <li>Database constraint and version conflicts become 409 without exposing constraint names or SQL.</li>
 *   <li>Unexpected errors are logged server-side and return a generic 500 body.</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Request validation failed.");
        problem.setTitle("Validation error");
        List<FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldViolation(error.getField(), error.getDefaultMessage()))
                .toList();
        problem.setProperty("errors", violations);
        return ResponseEntity.badRequest().body(enrich(problem, "VALIDATION_FAILED"));
    }

    /** Malformed JSON, wrong types and unknown properties (e.g. a smuggled {@code workspaceId}). */
    @Override
    protected @Nullable ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof RequestSizeLimitFilter.RequestTooLargeException) {
                // A body of unknown length passed the limit while it was read.
                return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(enrich(ProblemDetail
                        .forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "The request body is too large."),
                        "REQUEST_TOO_LARGE"));
            }
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "The request body is malformed or contains unsupported fields.");
        return ResponseEntity.badRequest().body(enrich(problem, "MALFORMED_REQUEST"));
    }

    /** An unknown path: no word about how the server looks things up (it said "No static resource ..."). */
    @Override
    protected @Nullable ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(enrich(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Not found."), "NOT_FOUND"));
    }

    /** A path or query value of the wrong type, e.g. an id that is not a UUID. The value itself is not echoed. */
    @Override
    protected @Nullable ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        String name = ex.getPropertyName() == null ? "a parameter" : "'" + ex.getPropertyName() + "'";
        return ResponseEntity.badRequest().body(enrich(
                ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid value for " + name + "."),
                "BAD_REQUEST"));
    }

    /** A multipart upload above {@code spring.servlet.multipart.max-file-size} (5 MB, BD-11). */
    @Override
    protected @Nullable ResponseEntity<Object> handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE,
                "Documents can be at most 5 MB.");
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(enrich(problem, "FILE_TOO_LARGE"));
    }

    /** Adds {@code code} and {@code requestId} to every problem produced by the base class. */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
            HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem
                && problem.getProperties() == null) {
            enrich(problem, codeFor(statusCode));
        }
        return response;
    }

    /** Expected business/API errors: status + stable {@code code}; 429 also gets {@code Retry-After}. */
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
        ProblemDetail problem = enrich(ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage()), ex.code());
        if (!ex.errors().isEmpty()) {
            problem.setProperty("errors", ex.errors());
        }
        ex.properties().forEach(problem::setProperty);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(ex.status());
        if (ex.retryAfter() != null) {
            response.header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, ex.retryAfter().toSeconds())));
        }
        return response.body(problem);
    }

    /** Someone else changed the record since it was read (JPA {@code @Version}). */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail handleVersionConflict(ObjectOptimisticLockingFailureException ex) {
        return enrich(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "This record was changed by another request. Reload and try again."), "VERSION_CONFLICT");
    }

    /**
     * Last line of defence when a database constraint rejects a change that services should have caught.
     * Constraint names and SQL stay in the server log.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return enrich(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The request conflicts with the current state of the data."), "CONFLICT");
    }

    /** Authorization failures inside controllers/services (method security) stay 403, not 500. */
    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return enrich(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                "Your current identity is not allowed to do this."), "FORBIDDEN_ROLE");
    }

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthentication(AuthenticationException ex) {
        return enrich(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "A valid demo session is required."), "SESSION_REQUIRED");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
        problem.setTitle("Internal server error");
        return enrich(problem, "INTERNAL_ERROR");
    }

    private static ProblemDetail enrich(ProblemDetail problem, String code) {
        problem.setProperty("code", code);
        RequestIds.current().ifPresent(id -> problem.setProperty("requestId", id));
        return problem;
    }

    /** Stable code for framework errors without a specific mapping, e.g. 405 → METHOD_NOT_ALLOWED. */
    private static String codeFor(HttpStatusCode status) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        return resolved != null ? resolved.name() : "HTTP_" + status.value();
    }

    /** Field-level validation message returned to clients. */
    public record FieldViolation(String field, String message) {
    }
}
