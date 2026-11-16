package com.finpilot.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Meta-annotation for integration tests against the real local PostgreSQL test database
 * ({@code finpilot_test}). No in-memory substitute: constraints, types and SQL are PostgreSQL's own.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
public @interface PostgresIntegrationTest {
}
