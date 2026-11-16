package com.finpilot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class DemoPropertiesTest {

    private static DemoProperties create(String cookieName, boolean secure, String secret) {
        return new DemoProperties(Duration.ofMinutes(60), Duration.ofHours(4), cookieName, secure, secret, 10, 300, 120, 10, Duration.ofHours(1));
    }

    @Test
    void rejectsMissingOrShortSecret() {
        assertThatThrownBy(() -> create("fp_session", false, null)).hasMessageContaining("at least 32 bytes");
        assertThatThrownBy(() -> create("fp_session", false, "too-short")).hasMessageContaining("at least 32 bytes");
    }

    @Test
    void rejectsTheEnvExamplePlaceholder() {
        assertThatThrownBy(() -> create("fp_session", false, "replace_me_with_at_least_32_random_bytes"))
                .hasMessageContaining("placeholder");
    }

    @Test
    void hostPrefixedCookieRequiresSecure() {
        String secret = "a-perfectly-fine-secret-for-unit-tests-123";
        assertThatThrownBy(() -> create("__Host-fp_session", false, secret)).hasMessageContaining("__Host-");
        assertThat(create("__Host-fp_session", true, secret).cookieSecure()).isTrue();
    }

    @Test
    void toStringMasksTheSecret() {
        String secret = "a-perfectly-fine-secret-for-unit-tests-123";
        assertThat(create("fp_session", false, secret).toString()).doesNotContain(secret).contains("****");
    }
}
