package com.finpilot.supplier.seed;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.supplier.domain.SupplierDetails;
import com.finpilot.supplier.persistence.SupplierEntity;
import com.finpilot.supplier.persistence.SupplierRepository;

/**
 * Seed version 2: four fictional suppliers, one of them inactive (business-workflows §5.1). All names are invented,
 * all e-mail addresses are on reserved example domains. Created by SYSTEM; later seeders (purchase orders, invoices)
 * read them from {@link SeededSuppliers}.
 */
@Component
public class SupplierSeeder implements WorkspaceSeeder {

    private record SeedSupplier(String code, String name, String contactName, String email, CurrencyCode currency,
            int terms, boolean active) {
    }

    static final List<SeedSupplier> SUPPLIERS = List.of(
            new SeedSupplier("HARBOR-01", "Harbor Lane Office Supplies Ltd.", "Priya Natarajan",
                    "accounts@harborlane.example.com", CurrencyCode.GBP, 30, true),
            new SeedSupplier("COPPER-02", "Copperfield Logistics GmbH", "Lukas Brenner",
                    "billing@copperfield.example.com", CurrencyCode.EUR, 45, true),
            new SeedSupplier("BLUEPEAK-03", "Bluepeak IT Services Inc.", "Dana Whitfield",
                    "ar@bluepeak.example.com", CurrencyCode.USD, 30, true),
            new SeedSupplier("ORBIT-04", "Orbit Print & Packaging Co.", "Sam Okafor",
                    "invoices@orbitprint.example.com", CurrencyCode.USD, 15, false));

    private final SupplierRepository suppliers;

    public SupplierSeeder(SupplierRepository suppliers) {
        this.suppliers = suppliers;
    }

    @Override
    public int order() {
        return 200;
    }

    @Override
    public String name() {
        return "suppliers";
    }

    @Override
    public void seed(SeedContext context) {
        Map<String, SupplierEntity> byCode = new LinkedHashMap<>();
        for (SeedSupplier s : SUPPLIERS) {
            SupplierEntity supplier = SupplierEntity.create(context.workspaceId(), s.code(),
                    new SupplierDetails(s.name(), s.contactName(), s.email(), s.currency(), s.terms()),
                    null, context.createdAt());
            if (!s.active()) {
                supplier.deactivate(null, context.createdAt());
            }
            byCode.put(s.code(), suppliers.save(supplier));
        }
        context.publish(SeededSuppliers.class, new SeededSuppliers(byCode));
    }
}
