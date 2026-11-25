package com.finpilot.supplier.application;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.supplier.domain.SupplierStatus;
import com.finpilot.supplier.persistence.SupplierEntity;
import com.finpilot.supplier.persistence.SupplierRepository;

/**
 * The supplier module's public read API for other modules (purchase orders now, invoices later). Other modules never
 * use the supplier repository or entity directly — they depend on this narrow, workspace-scoped contract.
 */
@Service
@Transactional(readOnly = true)
public class SupplierDirectory {

    private final SupplierRepository suppliers;

    public SupplierDirectory(SupplierRepository suppliers) {
        this.suppliers = suppliers;
    }

    /** A supplier of {@code workspaceId}, or empty when it does not exist <em>in that workspace</em>. */
    public Optional<SupplierSummary> find(UUID workspaceId, UUID supplierId) {
        return suppliers.findByWorkspaceIdAndId(workspaceId, supplierId).map(SupplierDirectory::summary);
    }

    /** Summaries by id for display (ids from other workspaces are silently absent). */
    public Map<UUID, SupplierSummary> findAll(UUID workspaceId, Collection<UUID> supplierIds) {
        if (supplierIds.isEmpty()) {
            return Map.of();
        }
        return suppliers.findByWorkspaceIdAndIdIn(workspaceId, supplierIds).stream()
                .map(SupplierDirectory::summary)
                .collect(Collectors.toUnmodifiableMap(SupplierSummary::id, Function.identity()));
    }

    /** Whether a supplier with exactly this name (any case) exists in the workspace. */
    public boolean existsNamed(UUID workspaceId, String name) {
        return suppliers.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name);
    }

    private static SupplierSummary summary(SupplierEntity s) {
        return new SupplierSummary(s.getId(), s.getSupplierCode(), s.getName(), s.getStatus(), s.getDefaultCurrency());
    }

    /** What other modules may know about a supplier. */
    public record SupplierSummary(UUID id, String supplierCode, String name, SupplierStatus status,
            CurrencyCode defaultCurrency) {

        public boolean isActive() {
            return status == SupplierStatus.ACTIVE;
        }
    }
}
