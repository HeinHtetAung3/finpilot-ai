package com.finpilot.config;

import java.util.Locale;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the production profile with settings that would make the public demo unsafe (security-design
 * §4, Phase 11): the database connection must be encrypted, and the session cookie must be Secure with the
 * {@code __Host-} prefix. A wrong environment variable then fails the deploy instead of going live.
 *
 * <p>A {@link BeanFactoryPostProcessor}, so it runs before any ordinary bean is created: before the connection pool
 * or Flyway open a connection. As an ordinary bean it ran after Flyway had already connected (and sent the password)
 * over the unencrypted connection it was meant to prevent.
 */
@Component
@Profile("prod")
public class ProductionSafetyCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        check(environment.getRequiredProperty("spring.datasource.url"),
                environment.getRequiredProperty("finpilot.demo.cookie-secure", Boolean.class),
                environment.getRequiredProperty("finpilot.demo.cookie-name"));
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
