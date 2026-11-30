package com.finpilot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.NestedExceptionUtils;

import com.finpilot.FinPilotApplication;

/**
 * Starts the real application with the production profile and an unencrypted database URL. The safety check must stop
 * the start before anything connects to the database: port 1 refuses connections, so a connection attempt would end
 * in a different error.
 */
class ProductionStartupTest {

    @Test
    void refusesAnUnencryptedDatabaseBeforeConnectingToIt() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(FinPilotApplication.class)
                .profiles("prod")
                .properties(
                        "DATABASE_URL=jdbc:postgresql://127.0.0.1:1/none",
                        "DB_USERNAME=none",
                        "DB_PASSWORD=none",
                        "CSRF_SECRET=startup-test-key-that-is-long-enough-0123456789",
                        "server.port=0",
                        "spring.main.banner-mode=off");

        assertThatThrownBy(() -> app.run().close()).satisfies(thrown -> assertThat(
                NestedExceptionUtils.getMostSpecificCause(thrown))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("encrypted database connection"));
    }
}
