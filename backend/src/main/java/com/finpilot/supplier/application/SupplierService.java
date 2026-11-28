package com.finpilot.supplier.application;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.web.ApiException;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;
import com.finpilot.supplier.domain.SupplierDetails;
import com.finpilot.supplier.domain.SupplierStatus;
import com.finpilot.supplier.persistence.SupplierEntity;
import com.finpilot.supplier.persistence.SupplierRepository;

/**
 * Supplier management (BR-03, business-workflows §3.1). Every operation is scoped to the caller's workspace from the
 * {@link DemoPrincipal}; changes require the AP_CLERK role and are audited in the same transaction.
 */
@Service
public class SupplierService {

    private static final String UNIQUE_CODE_CONSTRAINT = "uk_suppliers_workspace_code";

    private final SupplierRepository suppliers;
    private final AuditService audit;
    private final Clock clock;

    public SupplierService(SupplierRepository suppliers, AuditService audit, Clock clock) {
        this.suppliers = suppliers;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param status {@code null} for all statuses
     * @param currency {@code null} for every default currency
     * @param query optional text matched against name and code
     */
    @Transactional(readOnly = true)
    public Page<SupplierView> list(DemoPrincipal principal, SupplierStatus status, CurrencyCode currency, String query,
            Pageable pageable) {
        Set<SupplierStatus> statuses = status == null ? EnumSet.allOf(SupplierStatus.class) : EnumSet.of(status);
        Set<CurrencyCode> currencies = currency == null ? EnumSet.allOf(CurrencyCode.class) : EnumSet.of(currency);
        return suppliers.findByWorkspaceIdFiltered(principal.workspaceId(), statuses, currencies, likePattern(query),
                pageable)
                .map(SupplierView::of);
    }

    @Transactional(readOnly = true)
    public SupplierView get(DemoPrincipal principal, UUID id) {
        return SupplierView.of(load(principal, id));
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public SupplierView create(DemoPrincipal principal, String supplierCode, SupplierDetails details) {
        if (suppliers.existsByWorkspaceIdAndSupplierCode(principal.workspaceId(), supplierCode)) {
            throw duplicateCode(supplierCode);
        }
        SupplierEntity supplier = SupplierEntity.create(principal.workspaceId(), supplierCode, details,
                principal.actorId(), now());
        try {
            supplier = suppliers.saveAndFlush(supplier);
        }
        catch (DataIntegrityViolationException ex) {
            // Two concurrent creates with the same code: the database unique constraint is the final arbiter.
            if (String.valueOf(ex.getMostSpecificCause().getMessage()).contains(UNIQUE_CODE_CONSTRAINT)) {
                throw duplicateCode(supplierCode);
            }
            throw ex;
        }
        audit.record(AuditActor.of(principal), event("SUPPLIER_CREATED", supplier)
                .summary("Supplier " + supplier.getSupplierCode() + " created (" + supplier.getName() + ")")
                .build());
        return SupplierView.of(supplier);
    }

    /**
     * Updates editable fields. {@code expectedVersion} must equal the current version (the client saw the latest
     * state); otherwise 409 VERSION_CONFLICT. An update that changes nothing is not saved or audited.
     */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public SupplierView update(DemoPrincipal principal, UUID id, long expectedVersion, SupplierDetails details) {
        SupplierEntity supplier = load(principal, id);
        if (supplier.getVersion() != expectedVersion) {
            throw ApiException.conflict("VERSION_CONFLICT",
                    "This supplier was changed by another request. Reload and try again.");
        }
        Map<String, String[]> changes = supplier.update(details, principal.actorId(), now());
        if (changes.isEmpty()) {
            return SupplierView.of(supplier);
        }
        supplier = suppliers.saveAndFlush(supplier); // version is incremented here
        AuditEvent.Builder event = event("SUPPLIER_UPDATED", supplier)
                .summary("Supplier " + supplier.getSupplierCode() + " updated (" + String.join(", ", changes.keySet())
                        + ")");
        changes.forEach((field, fromTo) -> event.change(field, fromTo[0], fromTo[1]));
        audit.record(AuditActor.of(principal), event.build());
        return SupplierView.of(supplier);
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public SupplierView deactivate(DemoPrincipal principal, UUID id) {
        SupplierEntity supplier = load(principal, id);
        if (supplier.getStatus() != SupplierStatus.ACTIVE) {
            throw ApiException.conflict("INVALID_STATE", "Only an active supplier can be deactivated.");
        }
        supplier.deactivate(principal.actorId(), now());
        return saveStatusChange(principal, supplier, "SUPPLIER_DEACTIVATED", "deactivated", SupplierStatus.ACTIVE);
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public SupplierView reactivate(DemoPrincipal principal, UUID id) {
        SupplierEntity supplier = load(principal, id);
        if (supplier.getStatus() != SupplierStatus.INACTIVE) {
            throw ApiException.conflict("INVALID_STATE", "Only an inactive supplier can be reactivated.");
        }
        supplier.reactivate(principal.actorId(), now());
        return saveStatusChange(principal, supplier, "SUPPLIER_REACTIVATED", "reactivated", SupplierStatus.INACTIVE);
    }

    private SupplierView saveStatusChange(DemoPrincipal principal, SupplierEntity supplier, String action,
            String verb, SupplierStatus previous) {
        SupplierEntity saved = suppliers.saveAndFlush(supplier);
        audit.record(AuditActor.of(principal), event(action, saved)
                .summary("Supplier " + saved.getSupplierCode() + " " + verb)
                .change("status", previous, saved.getStatus())
                .build());
        return SupplierView.of(saved);
    }

    /** Missing and foreign ids look identical (404), so a visitor learns nothing about other workspaces. */
    private SupplierEntity load(DemoPrincipal principal, UUID id) {
        return suppliers.findByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Supplier"));
    }

    private static AuditEvent.Builder event(String action, SupplierEntity supplier) {
        return AuditEvent.of(action, "SUPPLIER").entity(supplier.getId(), supplier.getSupplierCode());
    }

    private static ApiException duplicateCode(String code) {
        return ApiException.conflict("DUPLICATE_SUPPLIER_CODE",
                "A supplier with code " + code + " already exists in this workspace.");
    }

    /** Lower-case LIKE pattern with user wildcards escaped ({@code !} is the escape character). */
    static String likePattern(String query) {
        if (query == null || query.isBlank()) {
            return "%";
        }
        String escaped = query.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }

    private Instant now() {
        return clock.instant();
    }
}
