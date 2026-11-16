package com.finpilot.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class FixedWindowRateLimiterTest {

    /** Manually advanced clock — no sleeping in tests. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-15T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(3, Duration.ofHours(1), clock);

    @Test
    void allowsUpToTheLimitThenReportsRetryAfter() {
        assertThat(limiter.tryAcquire("1.2.3.4")).isEmpty();
        assertThat(limiter.tryAcquire("1.2.3.4")).isEmpty();
        assertThat(limiter.tryAcquire("1.2.3.4")).isEmpty();

        clock.advance(Duration.ofMinutes(15));
        assertThat(limiter.tryAcquire("1.2.3.4")).contains(Duration.ofMinutes(45));
    }

    @Test
    void keysAreIndependent() {
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire("1.2.3.4");
        }
        assertThat(limiter.tryAcquire("1.2.3.4")).isPresent();
        assertThat(limiter.tryAcquire("5.6.7.8")).isEmpty();
    }

    @Test
    void windowResetsAfterItsDuration() {
        for (int i = 0; i < 4; i++) {
            limiter.tryAcquire("1.2.3.4");
        }
        clock.advance(Duration.ofHours(1));
        assertThat(limiter.tryAcquire("1.2.3.4")).isEmpty();
    }
}
