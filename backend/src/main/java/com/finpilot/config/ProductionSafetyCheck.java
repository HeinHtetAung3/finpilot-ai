package com.finpilot.config;

import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the production profile with settings that would make the public demo unsafe (security-design
 * §4, Phase 11): the database connection must be encrypted, and the session cookie must be Secure with the
 * {@code __Host-} prefix. A wrong environment variable then fails the deploy instead of going live.
 */
@Component
@Profile("prod")
public class ProductionSafetyCheck {

    public ProductionSafetyCheck(@Value("${spring.datasource.url}") String databaseUrl,
            @Value("${finpilot.demo.cookie-secure}") boolean cookieSecure,
            @Value("${finpilot.demo.cookie-name}") String cookieName) {
        check(databaseUrl, cookieSecure, cookieName);
    }

    static void check(String databaseUrl, boolean cookieSecure, String cookieName) {
        String url = databaseUrl.toLowerCase(Locale.ROOT);
        if (!(url.contains("sslmode=require") || url.contains("sslmode=verify-ca")
                || url.contains("sslmode=verify-full"))) {
            throw new IllegalStateException(
                    "Production needs an encrypted database connection: add sslmode=require (or verify-full) to "
                            + "DATABASE_URL.");
        }
        if (!cookieSecure || !cookieName.startsWith("__Host-")) {
            throw new IllegalStateException("Production needs the Secure __Host- session cookie.");
        }
    }
}
