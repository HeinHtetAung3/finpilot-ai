package com.finpilot.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Demo session and abuse-control settings ({@code finpilot.demo.*}). Defaults follow
 * docs/security-design.md §8 and §11; every value can be overridden per environment.
 *
 * @param sessionIdleTimeout             session ends after this much inactivity
 * @param sessionAbsoluteLifetime        hard session (and workspace) lifetime
 * @param cookieName                     {@code fp_session} locally; {@code __Host-fp_session} in production
 * @param cookieSecure                   {@code true} in production (HTTPS); {@code false} for http://localhost
 * @param csrfSecret                     HMAC key for session-bound CSRF tokens; at least 32 bytes, from env
 * @param sessionCreationLimitPerHour    max new demos per client IP per hour
 * @param maxActiveWorkspaces            global cap on concurrently active demo workspaces
 * @param mutationLimitPerMinute         max state-changing requests per session per minute
 * @param resetLimitPerHour              max workspace resets per session per hour
 * @param cleanupGracePeriod             how long an expired workspace is kept before the cleanup job deletes it
 */
@ConfigurationProperties("finpilot.demo")
public record DemoProperties(
        @DefaultValue("60m") Duration sessionIdleTimeout,
        @DefaultValue("4h") Duration sessionAbsoluteLifetime,
        @DefaultValue("fp_session") String cookieName,
        @DefaultValue("false") boolean cookieSecure,
        String csrfSecret,
        @DefaultValue("10") int sessionCreationLimitPerHour,
        @DefaultValue("300") int maxActiveWorkspaces,
        @DefaultValue("120") int mutationLimitPerMinute,
        @DefaultValue("10") int resetLimitPerHour,
        @DefaultValue("1h") Duration cleanupGracePeriod) {

    private static final int MIN_SECRET_BYTES = 32;

    public DemoProperties {
        // Fail fast at startup instead of running with a weak or missing CSRF key.
        if (csrfSecret == null || csrfSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "finpilot.demo.csrf-secret (env CSRF_SECRET) must be set to at least 32 bytes");
        }
        if (csrfSecret.startsWith("replace_me")) {
            throw new IllegalStateException(
                    "finpilot.demo.csrf-secret still has the .env.example placeholder; generate a random value");
        }
        if (cookieName.startsWith("__Host-") && !cookieSecure) {
            throw new IllegalStateException("A __Host- cookie requires finpilot.demo.cookie-secure=true");
        }
    }

    /** Never print the secret (records generate toString with all fields by default). */
    @Override
    public String toString() {
        return "DemoProperties[sessionIdleTimeout=" + sessionIdleTimeout + ", sessionAbsoluteLifetime="
                + sessionAbsoluteLifetime + ", cookieName=" + cookieName + ", cookieSecure=" + cookieSecure
                + ", csrfSecret=****, sessionCreationLimitPerHour=" + sessionCreationLimitPerHour
                + ", maxActiveWorkspaces=" + maxActiveWorkspaces + ", mutationLimitPerMinute="
                + mutationLimitPerMinute + ", resetLimitPerHour=" + resetLimitPerHour + ", cleanupGracePeriod="
                + cleanupGracePeriod + "]";
    }
}
