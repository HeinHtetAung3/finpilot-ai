package com.finpilot.invoice.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.web.ApiException;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.invoice.persistence.InvoiceEntity;
import com.finpilot.invoice.persistence.InvoiceRepository;
import com.finpilot.supplier.application.SupplierDirectory;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/**
 * The invoice module's contract for the approval workflow (business-workflows §3.4 and §3.6). The approval module
 * never touches invoice entities: it moves an invoice through submission and decision with these calls, always after
 * the row lock order <b>purchase order → invoice → approval request</b> has been respected by the caller.
 */
@Service
public class InvoiceWorkflow {

    private final InvoiceRepository invoices;
    private final SupplierDirectory suppliers;
    private final Clock clock;

    public InvoiceWorkflow(InvoiceRepository invoices, SupplierDirectory suppliers, Clock clock) {
        this.invoices = invoices;
        this.suppliers = suppliers;
        this.clock = clock;
    }

    /**
     * WF-50: moves the draft (already locked by the submit run) to {@code PENDING_APPROVAL}. Its match status must be
     * {@code MATCHED} from the run in this transaction. The partial unique index on accepted supplier numbers is the
     * last guard against two submitted invoices with the same number (M10 normally finds it first).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public WorkflowInvoice submit(UUID workspaceId, UUID invoiceId, UUID actorId) {
        InvoiceEntity invoice = lock(workspaceId, invoiceId);
        if (invoice.getStatus() != InvoiceStatus.DRAFT || invoice.getMatchStatus() != MatchStatus.MATCHED) {
            throw ApiException.conflict("INVALID_STATE", "Only a matched draft invoice can be submitted.");
        }
        invoice.submit(actorId, clock.instant());
        try {
            invoice = invoices.saveAndFlush(invoice);
        }
        catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("DUPLICATE_INVOICE",
                    "Another submitted invoice from this supplier has the same invoice number.");
        }
        return view(invoice, suppliers.find(workspaceId, invoice.getSupplierId()).orElse(null));
    }

    /**
     * Locks the invoice of a request before the request itself (lock order invoice → request), so concurrent
     * decisions and submissions on it are serialised. The caller checks the states.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public WorkflowInvoice lockForDecision(UUID workspaceId, UUID invoiceId) {
        InvoiceEntity invoice = lock(workspaceId, invoiceId);
        return view(invoice, suppliers.find(workspaceId, invoice.getSupplierId()).orElse(null));
    }

    /** Records approve/reject on the invoice locked by {@link #lockForDecision}; it must be pending approval. */
    @Transactional(propagation = Propagation.MANDATORY)
    public WorkflowInvoice recordDecision(UUID workspaceId, UUID invoiceId, boolean approved, UUID actorId) {
        InvoiceEntity invoice = lock(workspaceId, invoiceId);
        if (invoice.getStatus() != InvoiceStatus.PENDING_APPROVAL) {
            throw ApiException.conflict("INVALID_STATE", "This invoice is no longer pending approval.");
        }
        invoice.recordDecision(approved, actorId, clock.instant());
        invoice = invoices.saveAndFlush(invoice);
        return view(invoice, suppliers.find(workspaceId, invoice.getSupplierId()).orElse(null));
    }

    /**
     * Seed data only: marks an approved seeded invoice payment-ready as a seeded identity, through the same entity rule
     * as {@code InvoiceService#markPaymentReady} and without an audit event (the seed is audited as a whole).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public WorkflowInvoice markPaymentReadyForSeed(UUID workspaceId, UUID invoiceId, UUID actorId) {
        InvoiceEntity invoice = lock(workspaceId, invoiceId);
        invoice.markPaymentReady(actorId, clock.instant());
        invoice = invoices.saveAndFlush(invoice);
        return view(invoice, suppliers.find(workspaceId, invoice.getSupplierId()).orElse(null));
    }

    /** Invoice summaries for the approval queue; ids of other workspaces are silently absent. */
    @Transactional(readOnly = true)
    public Map<UUID, WorkflowInvoice> summaries(UUID workspaceId, Collection<UUID> invoiceIds) {
        if (invoiceIds.isEmpty()) {
            return Map.of();
        }
        var list = invoices.findByWorkspaceIdAndIdIn(workspaceId, invoiceIds);
        Map<UUID, SupplierSummary> supplierById = suppliers.findAll(workspaceId,
                list.stream().map(InvoiceEntity::getSupplierId).collect(Collectors.toSet()));
        return list.stream().map(i -> view(i, supplierById.get(i.getSupplierId())))
                .collect(Collectors.toMap(WorkflowInvoice::id, Function.identity()));
    }

    /** 404 unless the invoice exists in this workspace. */
    @Transactional(readOnly = true)
    public void requireExists(UUID workspaceId, UUID invoiceId) {
        invoices.findByWorkspaceIdAndId(workspaceId, invoiceId).orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private InvoiceEntity lock(UUID workspaceId, UUID invoiceId) {
        return invoices.findForUpdateByWorkspaceIdAndId(workspaceId, invoiceId)
                .orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private static WorkflowInvoice view(InvoiceEntity i, SupplierSummary supplier) {
        return new WorkflowInvoice(i.getId(), i.getReference(), i.getRevision(), i.getStatus().name(),
                i.getSupplierId(), supplier == null ? null : supplier.name(), i.getSupplierInvoiceNumber(),
                i.getCurrency().name(), i.getTotalAmount(), i.getInvoiceDate(), i.getDueDate());
    }

    /** What the approval workflow shows and records about an invoice. */
    public record WorkflowInvoice(UUID id, String reference, int revision, String status, UUID supplierId,
            String supplierName, String supplierInvoiceNumber, String currency, BigDecimal totalAmount,
            LocalDate invoiceDate, LocalDate dueDate) {
    }
}
