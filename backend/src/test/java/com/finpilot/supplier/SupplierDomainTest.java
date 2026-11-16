package com.finpilot.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.supplier.domain.SupplierDetails;
import com.finpilot.supplier.domain.SupplierStatus;
import com.finpilot.supplier.persistence.SupplierEntity;

/** Supplier rules without Spring or a database. */
class SupplierDomainTest {

    private static final Instant T0 = Instant.parse("2026-03-01T09:00:00Z");
    private static final Instant T1 = Instant.parse("2026-03-02T09:00:00Z");
    private final UUID workspace = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();

    private SupplierEntity supplier() {
        return SupplierEntity.create(workspace, "ACME-01",
                new SupplierDetails("Acme Ltd", "Ann", "ap@acme.example.com", CurrencyCode.EUR, 30), actor, T0);
    }

    @Test
    void detailsAreNormalised() {
        SupplierDetails details = new SupplierDetails("  Acme Ltd ", "   ", " ap@acme.example.com ", CurrencyCode.USD,
                10);

        assertThat(details.name()).isEqualTo("Acme Ltd");
        assertThat(details.contactName()).isNull();
        assertThat(details.contactEmail()).isEqualTo("ap@acme.example.com");
    }

    @Test
    void newSuppliersAreActive() {
        SupplierEntity s = supplier();

        assertThat(s.getStatus()).isEqualTo(SupplierStatus.ACTIVE);
        assertThat(s.getDeactivatedAt()).isNull();
        assertThat(s.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void updateReportsOnlyChangedAllowListedFields() {
        SupplierEntity s = supplier();

        Map<String, String[]> changes = s.update(
                new SupplierDetails("Acme Ltd", "Ann", "billing@acme.example.com", CurrencyCode.GBP, 30), actor, T1);

        assertThat(changes).containsOnlyKeys("contactEmail", "defaultCurrency");
        assertThat(changes.get("defaultCurrency")).containsExactly("EUR", "GBP");
        assertThat(s.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void anUnchangedUpdateTouchesNothing() {
        SupplierEntity s = supplier();

        assertThat(s.update(new SupplierDetails("Acme Ltd", "Ann", "ap@acme.example.com", CurrencyCode.EUR, 30),
                actor, T1)).isEmpty();
        assertThat(s.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void lifecycleGuardsInvalidTransitions() {
        SupplierEntity s = supplier();

        assertThatThrownBy(() -> s.reactivate(actor, T1)).isInstanceOf(IllegalStateException.class);
        s.deactivate(actor, T1);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.INACTIVE);
        assertThat(s.getDeactivatedAt()).isEqualTo(T1);
        assertThatThrownBy(() -> s.deactivate(actor, T1)).isInstanceOf(IllegalStateException.class);
        s.reactivate(actor, T1);
        assertThat(s.getDeactivatedAt()).isNull();
    }
}
