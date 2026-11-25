package com.finpilot.invoice.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.audit.application.AuditTrail;
import com.finpilot.common.money.Money;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.GlobalExceptionHandler.FieldViolation;
import com.finpilot.invoice.application.InvoiceViews.Detail;
import com.finpilot.invoice.application.InvoiceViews.DuplicateRef;
import com.finpilot.invoice.application.InvoiceViews.Line;
import com.finpilot.invoice.application.InvoiceViews.OrderLineRef;
import com.finpilot.invoice.application.InvoiceViews.OrderRef;
import com.finpilot.invoice.application.InvoiceViews.Summary;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.invoice.persistence.InvoiceEntity;
import com.finpilot.invoice.persistence.InvoiceRepository;
import com.finpilot.invoice.persistence.InvoiceRepository.InvoiceLineTotals;
import com.finpilot.purchaseorder.application.PurchaseOrderDirectory;
import com.finpilot.purchaseorder.application.PurchaseOrderDirectory.OrderLine;
import com.finpilot.purchaseorder.application.PurchaseOrderDirectory.OrderSummary;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;
import com.finpilot.supplier.application.SupplierDirectory;
import com.finpilot.supplier.application.SupplierDirectory.SupplierSummary;

/**
 * Invoices (BR-06, business-workflows §3.4): the draft lifecycle. Workspace from the principal on every call; changes
 * need AP_CLERK and are audited in the same transaction. Saving checks only that references exist in the workspace
 * and the supplier is active; whether supplier, PO, currency, lines and totals agree is reported by matching.
 */
@Service
public class InvoiceService {

    static final String ENTITY_TYPE = "INVOICE";

    private final InvoiceRepository invoices;
    private final SupplierDirectory suppliers;
    private final PurchaseOrderDirectory orders;
    private final WorkspaceSequenceService sequences;
    private final AuditService audit;
    private final AuditTrail auditTrail;
    private final InvoiceDocumentService documents;
    private final Clock clock;

    public InvoiceService(InvoiceRepository invoices, SupplierDirectory suppliers, PurchaseOrderDirectory orders,
            WorkspaceSequenceService sequences, AuditService audit, AuditTrail auditTrail,
            InvoiceDocumentService documents, Clock clock) {
        this.invoices = invoices;
        this.suppliers = suppliers;
        this.orders = orders;
        this.sequences = sequences;
        this.audit = audit;
        this.auditTrail = auditTrail;
        this.documents = documents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Summary> list(DemoPrincipal principal, InvoiceStatus status, MatchStatus matchStatus,
            UUID supplierId, String query, Pageable pageable) {
        UUID workspace = principal.workspaceId();
        Set<InvoiceStatus> statuses = status == null ? EnumSet.allOf(InvoiceStatus.class) : EnumSet.of(status);
        Set<MatchStatus> matchStatuses = matchStatus == null ? EnumSet.allOf(MatchStatus.class)
                : EnumSet.of(matchStatus);
        String pattern = likePattern(query);
        Page<InvoiceEntity> page = supplierId == null
                ? invoices.findByWorkspaceIdFiltered(workspace, statuses, matchStatuses, pattern, pageable)
                : invoices.findByWorkspaceIdAndSupplierIdFiltered(workspace, supplierId, statuses, matchStatuses,
                        pattern, pageable);

        List<InvoiceEntity> content = page.getContent();
        Map<UUID, InvoiceLineTotals> totals = content.isEmpty() ? Map.of()
                : invoices.sumLinesByWorkspaceIdAndInvoiceIds(workspace,
                                content.stream().map(InvoiceEntity::getId).toList()).stream()
                        .collect(Collectors.toMap(InvoiceLineTotals::getInvoiceId, Function.identity()));
        Map<UUID, SupplierSummary> supplierById = suppliers.findAll(workspace,
                content.stream().map(InvoiceEntity::getSupplierId).collect(Collectors.toSet()));
        Map<UUID, OrderSummary> orderById = orders.findAll(workspace, content.stream()
                .map(InvoiceEntity::getPurchaseOrderId).filter(Objects::nonNull).collect(Collectors.toSet()));

        return page.map(i -> {
            InvoiceLineTotals t = totals.get(i.getId());
            return new Summary(i.getId(), i.getReference(), supplierById.get(i.getSupplierId()),
                    orderRef(orderById.get(i.getPurchaseOrderId())), i.getSupplierInvoiceNumber(),
                    i.getInvoiceDate(), i.getDueDate(), i.getCurrency(), i.getTotalAmount(), i.getStatus(),
                    i.getMatchStatus(), t == null ? 0 : t.getLineCount(), i.getCreatedAt());
        });
    }

    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID id) {
        return detail(principal, load(principal, id));
    }

    /** The invoice's audit history, oldest first (Phase 6 "history"). */
    @Transactional(readOnly = true)
    public List<AuditTrail.Entry> history(DemoPrincipal principal, UUID id) {
        InvoiceEntity invoice = load(principal, id);
        return auditTrail.forEntity(principal.workspaceId(), ENTITY_TYPE, invoice.getId());
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail create(DemoPrincipal principal, InvoiceDraft draft) {
        return createDraft(principal, draft, InvoiceSource.MANUAL);
    }

    /**
     * A draft from an extraction a human reviewed and confirmed (BR-13), with the document it was read from. Same
     * rules as manual entry; joins the confirmation's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @PreAuthorize(Roles.AP_CLERK)
    public ImportedDraft createFromExtraction(DemoPrincipal principal, InvoiceDraft draft, String filename,
            byte[] document) {
        Detail created = createDraft(principal, draft, InvoiceSource.AI_EXTRACTION);
        documents.upload(principal, created.id(), filename, document);
        return new ImportedDraft(created.id(), created.reference(), created.supplier().name(),
                created.purchaseOrder() == null ? null : created.purchaseOrder().poNumber());
    }

    /** What the extraction needs to know about the draft it became. */
    public record ImportedDraft(UUID id, String reference, String supplierName, String poNumber) {
    }

    private Detail createDraft(DemoPrincipal principal, InvoiceDraft draft, InvoiceSource source) {
        requireReferences(principal, draft);
        String reference = sequences.nextNumber(principal.workspaceId(), DocumentSequence.INVOICE);
        InvoiceEntity invoice = invoices.saveAndFlush(InvoiceEntity.createDraft(principal.workspaceId(), reference,
                draft, source, principal.actorId(), now()));
        audit.record(AuditActor.of(principal), event("INVOICE_CREATED", invoice)
                .summary("Invoice " + reference + " drafted (supplier no. " + invoice.getSupplierInvoiceNumber()
                        + ", " + invoice.getCurrency() + " " + Money.formatAmount(invoice.getTotalAmount()) + ")"
                        + (source == InvoiceSource.AI_EXTRACTION ? " from a reviewed extraction" : ""))
                .build());
        return detail(principal, invoice);
    }

    /** Replaces a draft's header and lines; {@code expectedVersion} protects against lost updates. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail update(DemoPrincipal principal, UUID id, long expectedVersion, InvoiceDraft draft) {
        InvoiceEntity invoice = load(principal, id);
        requireDraft(invoice, "Only a draft invoice can be edited.");
        if (invoice.getVersion() != expectedVersion) {
            throw ApiException.conflict("VERSION_CONFLICT",
                    "This invoice was changed by another request. Reload and try again.");
        }
        requireReferences(principal, draft);
        Map<String, String[]> changes = invoice.replaceDraft(draft, principal.actorId(), now());
        if (changes.isEmpty()) {
            return detail(principal, invoice);
        }
        invoice = invoices.saveAndFlush(invoice);
        AuditEvent.Builder event = event("INVOICE_UPDATED", invoice)
                .summary("Invoice " + invoice.getReference() + " updated (" + String.join(", ", changes.keySet())
                        + ")");
        changes.forEach((field, fromTo) -> event.change(field, fromTo[0], fromTo[1]));
        audit.record(AuditActor.of(principal), event.build());
        return detail(principal, invoice);
    }

    /** Discards a draft completely; submitted invoices are history. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public void discardDraft(DemoPrincipal principal, UUID id) {
        InvoiceEntity invoice = lock(principal, id); // serialised with a concurrent submission
        requireDraft(invoice, "Only a draft invoice can be discarded.");
        if (invoice.getRevision() > 1) {
            // WF-31: a revised draft has approval history (requests, decisions) that must stay.
            throw ApiException.conflict("INVALID_STATE",
                    "This draft was submitted before and has approval history, so it cannot be discarded.");
        }
        AuditEvent discarded = event("INVOICE_DRAFT_DISCARDED", invoice)
                .summary("Draft invoice " + invoice.getReference() + " discarded")
                .build();
        documents.removeAllOfDraft(principal.workspaceId(), id);
        invoices.deleteByWorkspaceIdAndId(principal.workspaceId(), id);
        audit.record(AuditActor.of(principal), discarded);
    }

    /** WF-31: {@code REJECTED → DRAFT} with the next revision; earlier requests and decisions stay as history. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail revise(DemoPrincipal principal, UUID id) {
        InvoiceEntity invoice = lock(principal, id);
        if (invoice.getStatus() != InvoiceStatus.REJECTED) {
            throw ApiException.conflict("INVALID_STATE", "Only a rejected invoice can be revised.");
        }
        int previousRevision = invoice.getRevision();
        MatchStatus previousMatch = invoice.getMatchStatus();
        invoice.revise(principal.actorId(), now());
        invoice = invoices.saveAndFlush(invoice);
        audit.record(AuditActor.of(principal), event("INVOICE_REVISED", invoice)
                .summary("Invoice " + invoice.getReference() + " reopened as revision " + invoice.getRevision()
                        + " after rejection")
                .change("status", InvoiceStatus.REJECTED, InvoiceStatus.DRAFT)
                .change("revision", previousRevision, invoice.getRevision())
                .change("matchStatus", previousMatch, invoice.getMatchStatus())
                .build());
        return detail(principal, invoice);
    }

    /** WF-33 / BR-15: {@code APPROVED → PAYMENT_READY}; a status only, no payment is created. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail markPaymentReady(DemoPrincipal principal, UUID id) {
        InvoiceEntity invoice = lock(principal, id);
        if (invoice.getStatus() != InvoiceStatus.APPROVED) {
            throw ApiException.conflict("INVALID_STATE", "Only an approved invoice can be marked payment-ready.");
        }
        invoice.markPaymentReady(principal.actorId(), now());
        invoice = invoices.saveAndFlush(invoice);
        audit.record(AuditActor.of(principal), event("INVOICE_PAYMENT_READY", invoice)
                .summary("Invoice " + invoice.getReference() + " marked payment-ready (" + invoice.getCurrency()
                        + " " + Money.formatAmount(invoice.getTotalAmount()) + "; no payment is created)")
                .change("status", InvoiceStatus.APPROVED, InvoiceStatus.PAYMENT_READY)
                .build());
        return detail(principal, invoice);
    }

    // --- helpers ---

    private InvoiceEntity lock(DemoPrincipal principal, UUID id) {
        return invoices.findForUpdateByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private InvoiceEntity load(DemoPrincipal principal, UUID id) {
        return invoices.findByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private static void requireDraft(InvoiceEntity invoice, String message) {
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw ApiException.conflict("INVALID_STATE", message);
        }
    }

    /**
     * Every id in the request must exist <em>in the caller's workspace</em> (another workspace's id behaves exactly
     * like a missing one); the supplier must be active (WF-03). Consistency between them is matching's job.
     */
    private void requireReferences(DemoPrincipal principal, InvoiceDraft draft) {
        UUID workspace = principal.workspaceId();
        SupplierSummary supplier = suppliers.find(workspace, draft.supplierId())
                .orElseThrow(() -> ApiException.unprocessable("REFERENCE_NOT_FOUND",
                        "The selected supplier does not exist in this workspace.")
                        .withErrors(List.of(new FieldViolation("supplierId", "does not exist"))));
        if (!supplier.isActive()) {
            throw ApiException.unprocessable("SUPPLIER_INACTIVE",
                    "Supplier " + supplier.supplierCode() + " is inactive; reactivate it or choose another.")
                    .withErrors(List.of(new FieldViolation("supplierId", "is inactive")));
        }
        List<FieldViolation> missing = new ArrayList<>();
        if (draft.purchaseOrderId() != null && orders.find(workspace, draft.purchaseOrderId()).isEmpty()) {
            missing.add(new FieldViolation("purchaseOrderId", "does not exist"));
        }
        Set<UUID> lineIds = new HashSet<>();
        draft.lines().forEach(l -> {
            if (l.purchaseOrderItemId() != null) {
                lineIds.add(l.purchaseOrderItemId());
            }
        });
        Map<UUID, OrderLine> found = orders.findLines(workspace, lineIds);
        for (int i = 0; i < draft.lines().size(); i++) {
            UUID lineId = draft.lines().get(i).purchaseOrderItemId();
            if (lineId != null && !found.containsKey(lineId)) {
                missing.add(new FieldViolation("lines[" + i + "].purchaseOrderItemId", "does not exist"));
            }
        }
        if (!missing.isEmpty()) {
            throw ApiException.unprocessable("REFERENCE_NOT_FOUND",
                    "A referenced purchase order or purchase order line does not exist in this workspace.")
                    .withErrors(missing);
        }
    }

    private Detail detail(DemoPrincipal principal, InvoiceEntity i) {
        UUID workspace = principal.workspaceId();
        SupplierSummary supplier = suppliers.find(workspace, i.getSupplierId()).orElseThrow();
        OrderRef order = i.getPurchaseOrderId() == null ? null
                : orderRef(orders.find(workspace, i.getPurchaseOrderId()).orElse(null));
        Map<UUID, OrderLine> poLines = orders.findLines(workspace, i.getItems().stream()
                .map(item -> item.getPurchaseOrderItemId()).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<Line> lines = i.getItems().stream()
                .map(item -> {
                    OrderLine po = item.getPurchaseOrderItemId() == null ? null
                            : poLines.get(item.getPurchaseOrderItemId());
                    return new Line(item.getId(), item.getLineNumber(),
                            po == null ? null : new OrderLineRef(po.id(), po.purchaseOrderId(), po.lineNumber(),
                                    po.description()),
                            item.getDescription(), item.getQuantity(), item.getUnitPrice(), item.getLineAmount());
                })
                .toList();
        List<DuplicateRef> duplicates = invoices.findPossibleDuplicatesByWorkspaceId(workspace, i.getSupplierId(),
                        i.getSupplierInvoiceNumberNormalized(), i.getId()).stream()
                .map(d -> new DuplicateRef(d.getId(), d.getReference(), d.getStatus()))
                .toList();
        BigDecimal linesTotal = i.linesTotal();
        return new Detail(i.getId(), i.getReference(), supplier, order, i.getSupplierInvoiceNumber(),
                i.getInvoiceDate(), i.getDueDate(), i.getCurrency(), i.getSubtotalAmount(), i.getTaxAmount(),
                i.getTotalAmount(), linesTotal, i.getStatus(), i.getMatchStatus(), i.getSource(), i.getRevision(),
                i.getNotes(), lines, duplicates, documents.list(workspace, i.getId()), i.getVersion(), i.getPaymentReadyAt(), i.getCreatedAt(),
                i.getUpdatedAt());
    }

    private static OrderRef orderRef(OrderSummary order) {
        return order == null ? null : new OrderRef(order.id(), order.poNumber());
    }

    private static AuditEvent.Builder event(String action, InvoiceEntity invoice) {
        return AuditEvent.of(action, ENTITY_TYPE).entity(invoice.getId(), invoice.getReference());
    }

    /** Lower-case LIKE pattern with user wildcards escaped ({@code !} is the escape character). */
    static String likePattern(String query) {
        if (query == null || query.isBlank()) {
            return "%";
        }
        return "%" + query.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private Instant now() {
        return clock.instant();
    }
}
