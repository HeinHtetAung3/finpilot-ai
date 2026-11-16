package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.finpilot.config.DemoProperties;

class CsrfTokenServiceTest {

    private static DemoProperties properties(String secret) {
        return new DemoProperties(Duration.ofMinutes(60), Duration.ofHours(4), "fp_session", false, secret, 10, 300, 120, 10, Duration.ofHours(1));
    }

    private final SessionTokenService tokens = new SessionTokenService();
    private final CsrfTokenService csrf = new CsrfTokenService(properties("unit-test-secret-0123456789-abcdefghij"));

    @Test
    void tokenIsDeterministicPerSessionAndDiffersBetweenSessions() {
        byte[] sessionA = tokens.issue().hash();
        byte[] sessionB = tokens.issue().hash();

        assertThat(csrf.tokenFor(sessionA)).isEqualTo(csrf.tokenFor(sessionA));
        assertThat(csrf.tokenFor(sessionA)).isNotEqualTo(csrf.tokenFor(sessionB));
    }

    @Test
    void matchesOnlyTheTokenOfTheSameSession() {
        byte[] sessionA = tokens.issue().hash();
        byte[] sessionB = tokens.issue().hash();

        assertThat(csrf.matches(csrf.tokenFor(sessionA), sessionA)).isTrue();
        assertThat(csrf.matches(csrf.tokenFor(sessionB), sessionA)).isFalse();
        assertThat(csrf.matches("", sessionA)).isFalse();
        assertThat(csrf.matches(null, sessionA)).isFalse();
    }

    @Test
    void differentSecretProducesDifferentTokens() {
        byte[] session = tokens.issue().hash();
        CsrfTokenService other = new CsrfTokenService(properties("another-unit-test-secret-0123456789-xyz"));

        assertThat(other.tokenFor(session)).isNotEqualTo(csrf.tokenFor(session));
    }
}
