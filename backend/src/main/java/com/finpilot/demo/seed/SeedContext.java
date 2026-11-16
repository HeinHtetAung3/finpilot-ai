package com.finpilot.demo.seed;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Shared state of one seed run: the target workspace, the creation instant every relative date is derived from, and
 * the outputs earlier seeders published for later ones (e.g. seeded suppliers that purchase orders will reference).
 */
public final class SeedContext {

    private final UUID workspaceId;
    private final Instant createdAt;
    private final int seedVersion;
    private final Map<Class<?>, Object> outputs = new HashMap<>();

    SeedContext(UUID workspaceId, Instant createdAt, int seedVersion) {
        this.workspaceId = Objects.requireNonNull(workspaceId);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.seedVersion = seedVersion;
    }

    public UUID workspaceId() {
        return workspaceId;
    }

    /** The workspace creation instant: the single clock reading all seeded timestamps and dates derive from. */
    public Instant createdAt() {
        return createdAt;
    }

    public int seedVersion() {
        return seedVersion;
    }

    /** Business date {@code days} before the workspace's creation day (UTC), e.g. an order date "10 days ago". */
    public LocalDate daysAgo(int days) {
        return LocalDate.ofInstant(createdAt, ZoneOffset.UTC).minusDays(days);
    }

    /** Makes a seeder's result available to seeders that run later. Each type may be published once. */
    public <T> void publish(Class<T> type, T value) {
        if (outputs.putIfAbsent(type, Objects.requireNonNull(value)) != null) {
            throw new IllegalStateException(type.getSimpleName() + " was already published in this seed run");
        }
    }

    /** A result published by an earlier seeder; fails clearly if the seeders are ordered wrongly. */
    public <T> T require(Class<T> type) {
        Object value = outputs.get(type);
        if (value == null) {
            throw new IllegalStateException(type.getSimpleName() + " has not been seeded yet; check seeder order()");
        }
        return type.cast(value);
    }
}
