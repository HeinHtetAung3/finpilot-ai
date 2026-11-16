package com.finpilot.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.finpilot.demo.domain.DemoRole;

class AuditActorTest {

    private final UUID workspace = UUID.randomUUID();

    @Test
    void roleSnapshotUsesDeclarationOrder() {
        AuditActor manager = AuditActor.actor(workspace, UUID.randomUUID(),
                Set.of(DemoRole.APPROVER, DemoRole.AP_CLERK));

        assertThat(manager.rolesSnapshot()).isEqualTo("AP_CLERK,APPROVER");
    }

    @Test
    void systemActorHasNoIdentity() {
        AuditActor system = AuditActor.system(workspace);

        assertThat(system.isSystem()).isTrue();
        assertThat(system.actorId()).isNull();
        assertThat(system.rolesSnapshot()).isEqualTo("SYSTEM");
    }

    @Test
    void auditEventBuilderRendersValuesAsStrings() {
        AuditEvent event = AuditEvent.of("SUPPLIER_UPDATED", "SUPPLIER")
                .summary("Updated")
                .change("paymentTermsDays", 30, 45)
                .change("contactEmail", null, "ap@example.com")
                .build();

        assertThat(event.changes()).containsEntry("paymentTermsDays", new AuditEvent.Change("30", "45"))
                .containsEntry("contactEmail", new AuditEvent.Change(null, "ap@example.com"));
    }
}
