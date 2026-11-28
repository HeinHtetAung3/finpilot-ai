package com.finpilot.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ProductionSafetyCheckTest {

    private static final String NEON = "jdbc:postgresql://ep-example.eu-central-1.aws.neon.tech/finpilot";

    @Test
    void acceptsAnEncryptedConnectionAndTheSecureHostCookie() {
        assertThatCode(() -> ProductionSafetyCheck.check(NEON + "?sslmode=require", true, "__Host-fp_session"))
                .doesNotThrowAnyException();
        assertThatCode(() -> ProductionSafetyCheck.check(NEON + "?SSLMODE=VERIFY-FULL", true, "__Host-fp_session"))
                .doesNotThrowAnyException();
    }

    @Test
    void refusesAnUnencryptedDatabaseConnection() {
        assertThatThrownBy(() -> ProductionSafetyCheck.check(NEON, true, "__Host-fp_session"))
                .hasMessageContaining("sslmode=require");
        assertThatThrownBy(() -> ProductionSafetyCheck.check(NEON + "?sslmode=prefer", true, "__Host-fp_session"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesAnInsecureCookie() {
        assertThatThrownBy(() -> ProductionSafetyCheck.check(NEON + "?sslmode=require", false, "__Host-fp_session"))
                .hasMessageContaining("Secure");
        assertThatThrownBy(() -> ProductionSafetyCheck.check(NEON + "?sslmode=require", true, "fp_session"))
                .hasMessageContaining("__Host-");
    }
}
