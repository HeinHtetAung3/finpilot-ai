package com.finpilot.support;

import java.sql.Connection;
import java.sql.SQLException;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Makes every integration-test run start from an <b>empty</b> database: clean, then apply all migrations.
 * This proves the migrations work from scratch, not just on top of an old local schema.
 *
 * <p>Safety guard: refuses to clean any database whose name does not end in {@code _test}, so a
 * misconfigured environment can never wipe the development database.
 */
@TestConfiguration(proxyBeanMethods = false)
public class CleanTestDatabaseConfig {

    @Bean
    FlywayMigrationStrategy cleanThenMigrate() {
        return flyway -> {
            assertIsTestDatabase(flyway);
            flyway.clean();
            flyway.migrate();
        };
    }

    /** Asks the live connection which database it is on, rather than trusting configuration strings. */
    private static void assertIsTestDatabase(Flyway flyway) {
        String databaseName;
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection()) {
            databaseName = connection.getCatalog();
        }
        catch (SQLException ex) {
            throw new IllegalStateException("Could not determine the integration-test database name", ex);
        }
        if (databaseName == null || !databaseName.endsWith("_test")) {
            throw new IllegalStateException(
                    "Refusing to clean database '" + databaseName + "': integration tests require a *_test database");
        }
    }
}
