package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.finpilot.security.SessionTokenService.IssuedToken;

class SessionTokenServiceTest {

    private final SessionTokenService service = new SessionTokenService();

    @Test
    void issuesUrlSafe256BitTokensWithMatchingHash() {
        IssuedToken issued = service.issue();

        assertThat(issued.token()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(issued.hash()).hasSize(32);
        assertThat(service.hash(issued.token())).isEqualTo(issued.hash());
        assertThat(service.isWellFormed(issued.token())).isTrue();
    }

    @Test
    void tokensAreUnique() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            tokens.add(service.issue().token());
        }
        assertThat(tokens).hasSize(1_000);
    }

    @Test
    void rejectsMalformedTokensBeforeAnyLookup() {
        assertThat(service.isWellFormed(null)).isFalse();
        assertThat(service.isWellFormed("")).isFalse();
        assertThat(service.isWellFormed("short")).isFalse();
        assertThat(service.isWellFormed("x".repeat(44))).isFalse();
        assertThat(service.isWellFormed("a".repeat(42) + "=")).isFalse();
        assertThat(service.isWellFormed("' OR 1=1 --" + "a".repeat(32))).isFalse();
    }

    @Test
    void toStringNeverRevealsTheToken() {
        IssuedToken issued = service.issue();
        assertThat(issued.toString()).doesNotContain(issued.token());
    }
}
