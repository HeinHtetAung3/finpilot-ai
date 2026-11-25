package com.finpilot.matching.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.apexception.application.ExceptionReconciler;
import com.finpilot.apexception.persistence.ApExceptionEntity;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.web.ApiException;
import com.finpilot.demo.application.ActorDirectory;
import com.finpilot.goodsreceipt.application.GoodsReceiptDirectory;
import com.finpilot.invoice.application.InvoiceMatching;
import com.finpilot.invoice.application.InvoiceMatching.MatchableInvoice;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.matching.application.MatchingViews.Actor;
import com.finpilot.matching.application.MatchingViews.Detail;
import com.finpilot.matching.application.MatchingViews.Discrepancy;
import com.finpilot.matching.application.MatchingViews.Line;
import com.finpilot.matching.application.MatchingViews.Summary;
import com.finpilot.matching.domain.MatchingEngine;
import com.finpilot.matching.domain.MatchingInput;
import com.finpilot.matching.domain.MatchingResult;
import com.finpilot.matching.persistence.MatchingRunEntity;
import com.finpilot.matching.persistence.MatchingRunRepository;
import com.finpilot.purchaseorder.application.PurchaseOrderMatching;
import com.finpilot.purchaseorder.application.PurchaseOrderMatching.MatchableOrder;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;

/**
 * Runs three-way matching on a draft invoice (BR-07, business-workflows §3.7 and §4) and keeps every run.
 *
 * <p>One transaction, locks in the fixed order <b>purchase order → invoice</b> (database-constraints §5):
 * <ol>
 *   <li>read the invoice's PO id (no lock) and lock that order, so received and billed quantities cannot change while
 *       they are read;</li>
 *   <li>lock the draft invoice and check it still points to the same order (otherwise 409, retry);</li>
 *   <li>collect receipts, quantities billed on other submitted invoices and duplicate numbers;</li>
 *   <li>evaluate the pure {@link MatchingEngine} with the current rule version;</li>
 *   <li>store the run with its snapshot, update {@code match_status}, audit.</li>
 * </ol>
 * AI plays no part: the engine is deterministic code and its inputs are database facts.
 */
@Service
public class MatchingService {

    static final String TRIGGER_MANUAL = "MANUAL";
    /** Run started by a submission (WF-61); its result is the approval evidence. */
    public static final String TRIGGER_SUBMIT = "SUBMIT";

    private final MatchingRunRepository runs;
    private final InvoiceMatching invoices;
    private final PurchaseOrderMatching orders;
    private final GoodsReceiptDirectory receipts;
    private final ActorDirectory actors;
    private final AuditService audit;
    private final ExceptionReconciler exceptions;
    private final JdbcClient jdbc;
    private final Clock clock;

    public MatchingService(MatchingRunRepository runs, InvoiceMatching invoices, PurchaseOrderMatching orders,
            GoodsReceiptDirectory receipts, ActorDirectory actors, AuditService audit, ExceptionReconciler exceptions,
            JdbcClient jdbc, Clock clock) {
        this.runs = runs;
        this.invoices = invoices;
        this.orders = orders;
        this.receipts = receipts;
        this.actors = actors;
        this.audit = audit;
        this.exceptions = exceptions;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** "Run matching" on a draft (manual trigger); does not change the workflow status. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail run(DemoPrincipal principal, UUID invoiceId) {
        Executed executed = execute(principal.workspaceId(), invoiceId, TRIGGER_MANUAL, principal.actorId());
        MatchingRunEntity run = executed.run();
        AuditEvent.Builder event = AuditEvent.of("INVOICE_MATCHED", "INVOICE")
                .entity(invoiceId, executed.invoiceReference())
                .summary("Matching run " + run.getRunNumber() + " on " + executed.invoiceReference() + ": "
                        + (run.getOutcome().equals("MATCHED") ? "matched"
                                : run.getDiscrepancies().size() + " discrepanc"
                                        + (run.getDiscrepancies().size() == 1 ? "y" : "ies") + " ("
                                        + run.getDiscrepancies().stream().map(d -> d.getCode()).distinct()
                                                .collect(Collectors.joining(", ")) + ")"));
        if (executed.previousStatus() != MatchStatus.valueOf(run.getOutcome())) {
            event.change("matchStatus", executed.previousStatus(), run.getOutcome());
        }
        ExceptionReconciler.Reconciled effect = executed.exceptions();
        if (effect.opened() > 0 || effect.resolved() > 0) {
            event.change("exceptions", null, effect.opened() + " opened, " + effect.resolved() + " resolved");
        }
        audit.record(AuditActor.of(principal), event.build());
        return describe(principal.workspaceId(), executed);
    }

    /** The response view of a run just executed, including its effect on exceptions. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Detail describe(UUID workspaceId, Executed executed) {
        return detail(workspaceId, executed.run(), executed.invoiceReference())
                .withExceptions(executed.exceptions().opened(), executed.exceptions().resolved());
    }

    /**
     * The matching run itself, without authorization or audit, for callers that own those (seed data, and submission
     * in Phase 8 with trigger SUBMIT). Joins the caller's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Executed execute(UUID workspaceId, UUID invoiceId, String trigger, UUID actorId) {
        UUID poId = invoices.purchaseOrderIdOf(workspaceId, invoiceId).orElse(null);
        MatchableOrder order = poId == null ? null : orders.lockForMatching(workspaceId, poId).orElse(null);
        MatchableInvoice invoice = invoices.lockDraft(workspaceId, invoiceId);
        if (!Objects.equals(invoice.purchaseOrderId(), poId)) {
            throw ApiException.conflict("CONCURRENT_CHANGE",
                    "The invoice's purchase order changed while matching started. Please run matching again.");
        }
        Set<UUID> poItemIds = order == null ? Set.of()
                : order.lines().stream().map(PurchaseOrderMatching.MatchableLine::id).collect(Collectors.toSet());
        Map<UUID, BigDecimal> received = order == null ? Map.of() : receipts.receivedByLine(workspaceId, order.id());
        Map<UUID, BigDecimal> billedElsewhere = invoices.billedElsewhere(workspaceId, poItemIds, invoiceId);
        List<String> duplicates = invoices.duplicateReferences(workspaceId, invoice);
        RuleVersion rules = currentRuleVersion();

        MatchingResult result = MatchingEngine.evaluate(new MatchingInput(
                new MatchingInput.Invoice(invoice.supplierId(), invoice.currency(), invoice.subtotalAmount(),
                        invoice.taxAmount(), invoice.totalAmount(), invoice.lines().stream()
                                .map(l -> new MatchingInput.InvoiceLine(l.lineNumber(), l.invoiceItemId(),
                                        l.purchaseOrderItemId(), l.quantity(), l.unitPrice(), l.lineAmount()))
                                .toList()),
                order == null ? null : new MatchingInput.Order(order.id(), order.poNumber(), order.supplierId(),
                        order.currency(), order.status(), order.billable(), order.lines().stream()
                                .map(l -> new MatchingInput.OrderLine(l.id(), l.lineNumber(), l.quantity(),
                                        l.unitPrice()))
                                .toList()),
                received, billedElsewhere, duplicates, rules.tolerance()));

        int runNumber = runs.findMaxRunNumberByWorkspaceIdAndInvoiceId(workspaceId, invoiceId) + 1;
        MatchingRunEntity run = runs.saveAndFlush(MatchingRunEntity.record(workspaceId, invoiceId, runNumber,
                rules.version(), rules.tolerance(), invoice.revision(), invoice.version(), trigger, result, actorId,
                clock.instant()));
        MatchStatus previous = invoices.recordMatchStatus(workspaceId, invoiceId, result.matched());
        ExceptionReconciler.Reconciled effect = exceptions.reconcile(workspaceId, invoiceId, run.getId(),
                result.discrepancies().stream()
                        .filter(d -> d.severity() == MatchingResult.Severity.BLOCKING)
                        .map(d -> new ApExceptionEntity.Finding(d.code().name(), d.severity().name(),
                                d.invoiceLineNumber(), d.purchaseOrderLineNumber(), d.expectedValue(),
                                d.actualValue(), d.message()))
                        .toList(),
                run.getCheckedAt());
        return new Executed(run, result, invoice.reference(), previous, effect);
    }

    @Transactional(readOnly = true)
    public Page<Summary> history(DemoPrincipal principal, UUID invoiceId, Pageable pageable) {
        UUID workspace = principal.workspaceId();
        invoices.requireExists(workspace, invoiceId);
        Page<MatchingRunEntity> page = runs.findByWorkspaceIdAndInvoiceIdOrderByRunNumberDesc(workspace, invoiceId,
                pageable);
        Map<UUID, ActorDirectory.ActorName> names = actors.names(workspace, page.getContent().stream()
                .map(MatchingRunEntity::getInitiatedByActorId).filter(Objects::nonNull).collect(Collectors.toSet()));
        return page.map(r -> new Summary(r.getId(), r.getInvoiceId(), r.getRunNumber(), r.getRuleVersion(),
                r.getTrigger(), r.getOutcome(), r.getDiscrepancies().size(), r.getCheckedAt(),
                actor(names, r.getInitiatedByActorId())));
    }

    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID runId) {
        MatchingRunEntity run = runs.findByWorkspaceIdAndId(principal.workspaceId(), runId)
                .orElseThrow(() -> ApiException.notFound("Matching result"));
        return detail(principal.workspaceId(), run,
                invoices.referenceOf(principal.workspaceId(), run.getInvoiceId()));
    }

    private Detail detail(UUID workspace, MatchingRunEntity r, String invoiceReference) {
        Map<UUID, ActorDirectory.ActorName> names = r.getInitiatedByActorId() == null ? Map.of()
                : actors.names(workspace, Set.of(r.getInitiatedByActorId()));
        return new Detail(r.getId(), r.getInvoiceId(), invoiceReference, r.getRunNumber(), r.getRuleVersion(),
                r.getPriceTolerancePercent(), r.getInvoiceRevision(), r.getInvoiceVersion(), r.getTrigger(),
                r.getOutcome(), r.getCheckedAt(), actor(names, r.getInitiatedByActorId()),
                r.getLines().stream().map(l -> new Line(l.getInvoiceLineNumber(), l.getPurchaseOrderLineNumber(),
                        l.getInvoicedQuantity(), l.getInvoiceUnitPrice(), l.getOrderedQuantity(), l.getPoUnitPrice(),
                        l.getReceivedQuantity(), l.getPreviouslyBilledQuantity(), l.getAvailableQuantity(),
                        l.getOutcome())).toList(),
                r.getDiscrepancies().stream().map(d -> new Discrepancy(d.getCode(), d.getSeverity(),
                        d.getInvoiceLineNumber(), d.getPurchaseOrderLineNumber(), d.getExpectedValue(),
                        d.getActualValue(), d.getTolerancePercent(), d.getMessage())).toList(), null, null);
    }

    private static Actor actor(Map<UUID, ActorDirectory.ActorName> names, UUID actorId) {
        if (actorId == null) {
            return new Actor("System", "Demo data");
        }
        ActorDirectory.ActorName name = names.get(actorId);
        return name == null ? null : new Actor(name.displayName(), name.title());
    }

    private RuleVersion currentRuleVersion() {
        return jdbc.sql("SELECT rule_version, price_tolerance_percent FROM matching_rule_versions WHERE is_current")
                .query((rs, n) -> new RuleVersion(rs.getInt("rule_version"),
                        rs.getBigDecimal("price_tolerance_percent")))
                .single();
    }

    private record RuleVersion(int version, BigDecimal tolerance) {
    }

    /** A stored run, the engine result it came from, and the invoice's match status before it. */
    public record Executed(MatchingRunEntity run, MatchingResult result, String invoiceReference,
            MatchStatus previousStatus, ExceptionReconciler.Reconciled exceptions) {
    }
}
