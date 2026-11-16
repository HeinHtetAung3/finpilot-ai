package com.finpilot.common.web;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;

/** Access to the current request's correlation id (set by {@link RequestIdFilter}). */
public final class RequestIds {

    public static final String MDC_KEY = "requestId";
    public static final String HEADER = "X-Request-Id";

    private RequestIds() {
    }

    public static Optional<String> current() {
        return Optional.ofNullable(MDC.get(MDC_KEY));
    }

    public static Optional<UUID> currentUuid() {
        return current().map(UUID::fromString);
    }
}
