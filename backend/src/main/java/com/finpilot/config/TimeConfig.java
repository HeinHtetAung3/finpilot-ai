package com.finpilot.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides a single UTC {@link Clock}. Injecting the clock (instead of calling {@code Instant.now()})
 * keeps time-dependent logic — session expiry, audit timestamps — deterministic in tests.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
