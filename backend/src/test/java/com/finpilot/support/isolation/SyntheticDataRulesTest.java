package com.finpilot.support.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SyntheticDataRulesTest {

    @Test
    void acceptsOnlyReservedExampleDomains() {
        String text = "ap@example.com, billing@northwind.example.com, ops@supplier.test, x@example.org";

        assertThat(SyntheticDataRules.nonExampleEmails(text)).isEmpty();
    }

    @Test
    void flagsRealLookingDomains() {
        String text = "{\"contact\":\"jane.doe@gmail.com\",\"cc\":\"ap@example.com.evil.io\"}";

        assertThat(SyntheticDataRules.nonExampleEmails(text))
                .containsExactly("jane.doe@gmail.com", "ap@example.com.evil.io");
    }
}
