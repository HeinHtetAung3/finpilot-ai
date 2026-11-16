package com.finpilot.demo.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.demo.domain.DemoWorkspaceStatus;
import com.finpilot.support.PostgresIntegrationTest;

/**
 * Round-trips the JPA mapping through PostgreSQL. Together with {@code ddl-auto: validate} (which fails
 * startup on any mismatch) this proves entity and Flyway schema agree.
 * {@code @Transactional} rolls each test back, keeping tests independent.
 */
@PostgresIntegrationTest
@Transactional
class DemoWorkspaceRepositoryIT {

    @Autowired
    private DemoWorkspaceRepository repository;

    @Test
    void savesAndLoadsWorkspaceWithUtcInstants() {
        // PostgreSQL timestamptz has microsecond precision; truncate so equality is exact.
        Instant createdAt = Instant.parse("2026-03-01T09:30:00.123456Z");
        Instant expiresAt = createdAt.plus(Duration.ofHours(2));
        UUID id = UUID.randomUUID();

        repository.saveAndFlush(new DemoWorkspaceEntity(id, 1, DemoWorkspaceStatus.ACTIVE, createdAt, expiresAt));

        DemoWorkspaceEntity loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.getSeedVersion()).isEqualTo(1);
        assertThat(loaded.getStatus()).isEqualTo(DemoWorkspaceStatus.ACTIVE);
        assertThat(loaded.getCreatedAt()).isEqualTo(createdAt.truncatedTo(ChronoUnit.MICROS));
        assertThat(loaded.getExpiresAt()).isEqualTo(expiresAt);
    }
}
