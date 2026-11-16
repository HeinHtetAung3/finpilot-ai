package com.finpilot.common.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Minimal in-memory fixed-window rate limiter (no Redis — see docs/security-design.md §11).
 *
 * <p>Limitation, by design: counts live in this JVM, so limits are per instance. That is acceptable for the
 * single-instance demo and is documented as the upgrade point for horizontal scaling.
 */
public class FixedWindowRateLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int limit;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(int limit, Duration window, Clock clock) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        this.limit = limit;
        this.window = window;
        this.clock = clock;
    }

    /**
     * Records one attempt for {@code key}.
     *
     * @return empty if allowed; otherwise how long until the window resets (for {@code Retry-After})
     */
    public Optional<Duration> tryAcquire(String key) {
        Instant now = clock.instant();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> !now.isBefore(w.start.plus(window)));
        }
        Window current = windows.compute(key, (k, existing) ->
                existing == null || !now.isBefore(existing.start.plus(window))
                        ? new Window(now, 1)
                        : new Window(existing.start, existing.count + 1));
        if (current.count <= limit) {
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, current.start.plus(window)));
    }

    private record Window(Instant start, int count) {
    }
}
