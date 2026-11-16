package com.finpilot.security;

import java.util.Optional;

/**
 * Port between the security layer and the demo module: turns a raw session token into a principal if, and
 * only if, the session is valid (not revoked, not idle/absolute-expired, workspace active).
 * Implemented by {@code com.finpilot.demo.application.DemoSessionAuthenticator}; keeping it an interface means
 * the security package does not depend on the demo module, and web-slice tests can mock it.
 */
public interface SessionPrincipalResolver {

    Optional<DemoPrincipal> resolve(String rawToken);
}
