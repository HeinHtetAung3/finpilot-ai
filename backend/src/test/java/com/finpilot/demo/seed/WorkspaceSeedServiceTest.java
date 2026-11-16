package com.finpilot.demo.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.finpilot.audit.application.AuditService;

/** Framework behaviour without a database: ordering, uniqueness, context hand-over, seed audit event. */
class WorkspaceSeedServiceTest {

    private final AuditService audit = mock(AuditService.class);
    private final List<String> calls = new ArrayList<>();

    private WorkspaceSeeder seeder(int order, String name) {
        return new WorkspaceSeeder() {
            @Override
            public int order() {
                return order;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public void seed(SeedContext context) {
                calls.add(name);
            }
        };
    }

    @Test
    void runsSeedersInOrderRegardlessOfRegistrationOrder() {
        WorkspaceSeedService service = new WorkspaceSeedService(
                List.of(seeder(300, "invoices"), seeder(100, "identities"), seeder(200, "suppliers")), audit);

        service.seed(UUID.randomUUID(), Instant.parse("2026-03-10T12:00:00Z"));

        assertThat(calls).containsExactly("identities", "suppliers", "invoices");
        assertThat(service.seederNames()).containsExactly("identities", "suppliers", "invoices");
    }

    @Test
    void rejectsTwoSeedersWithTheSameOrder() {
        assertThatThrownBy(() -> new WorkspaceSeedService(List.of(seeder(100, "a"), seeder(100, "b")), audit))
                .hasMessageContaining("share order 100");
    }

    @Test
    void recordsOneSystemAuditEventPerSeedRun() {
        UUID workspace = UUID.randomUUID();
        new WorkspaceSeedService(List.of(seeder(100, "identities")), audit).seed(workspace, Instant.now());

        verify(audit).record(argThat(actor -> actor.isSystem() && actor.workspaceId().equals(workspace)),
                argThat(event -> event.action().equals("WORKSPACE_SEEDED")
                        && event.summary().contains("seed version " + WorkspaceSeedService.SEED_VERSION)));
    }

    @Test
    void contextHandsOutputsToLaterSeedersAndExplainsOrderingMistakes() {
        SeedContext context = new SeedContext(UUID.randomUUID(), Instant.parse("2026-03-10T23:30:00Z"), 1);

        assertThatThrownBy(() -> context.require(String.class)).hasMessageContaining("check seeder order()");
        context.publish(String.class, "published");
        assertThat(context.require(String.class)).isEqualTo("published");
        assertThatThrownBy(() -> context.publish(String.class, "again")).hasMessageContaining("already published");
    }

    @Test
    void relativeBusinessDatesUseTheUtcCreationDay() {
        SeedContext context = new SeedContext(UUID.randomUUID(), Instant.parse("2026-03-10T23:30:00Z"), 1);

        assertThat(context.daysAgo(0)).isEqualTo(LocalDate.of(2026, 3, 10));
        assertThat(context.daysAgo(10)).isEqualTo(LocalDate.of(2026, 2, 28));
        verify(audit, org.mockito.Mockito.never()).record(any(), any());
    }
}
