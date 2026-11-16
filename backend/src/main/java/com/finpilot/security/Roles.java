package com.finpilot.security;

/**
 * SpEL expressions for {@code @PreAuthorize}, so role checks read the same everywhere:
 * {@code @PreAuthorize(Roles.AP_CLERK)}. An identity may hold several roles (the Finance Manager holds both).
 *
 * <p>Role checks answer "may this identity do this kind of action?". Rules that depend on <em>which</em> identity
 * acted (maker-checker: decider ≠ submitter) live in the domain services and the database.
 */
public final class Roles {

    public static final String AP_CLERK = "hasRole('AP_CLERK')";
    public static final String APPROVER = "hasRole('APPROVER')";

    private Roles() {
    }
}
