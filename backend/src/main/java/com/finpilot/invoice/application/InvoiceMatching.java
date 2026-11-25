package com.finpilot.invoice.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.web.ApiException;
import com.finpilot.goodsreceipt.application.GoodsReceivedEvent;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.invoice.persistence.InvoiceEntity;
import com.finpilot.invoice.persistence.InvoiceRepository;
import com.finpilot.invoice.persistence.InvoiceRepository.BilledQuantity;

/**
 * The invoice module's contract for matching (and submission later). Matching never touches invoice entities or the
 * repository directly: it locks a draft, reads what the rules need, and records the outcome through this class.
 */
@Service
public class InvoiceMatching {

    /** Invoices that reserve received quantity (business-workflows §4): submitted or later. Drafts do not. */
    private static final Set<InvoiceStatus> RESERVING = EnumSet.of(InvoiceStatus.PENDING_APPROVAL,
            InvoiceStatus.APPROVED, InvoiceStatus.PAYMENT_READY);

    private final InvoiceRepository invoices;
    private final Clock clock;

    public InvoiceMatching(InvoiceRepository invoices, Clock clock) {
        this.invoices = invoices;
        this.clock = clock;
    }

    /** The PO an invoice links to, read without a lock (to know which order to lock first); 404 if unknown. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> purchaseOrderIdOf(UUID workspaceId, UUID invoiceId) {
        return Optional.ofNullable(invoices.findOrderLinkByWorkspaceIdAndId(workspaceId, invoiceId)
                .orElseThrow(() -> ApiException.notFound("Invoice")).getPurchaseOrderId());
    }

    /** 404 unless the invoice exists in this workspace (history of another workspace's invoice = not found). */
    @Transactional(readOnly = true)
    public void requireExists(UUID workspaceId, UUID invoiceId) {
        load(workspaceId, invoiceId, false);
    }

    /** The invoice's reference (e.g. AP-000002) for display; 404 if unknown. */
    @Transactional(readOnly = true)
    public String referenceOf(UUID workspaceId, UUID invoiceId) {
        return load(workspaceId, invoiceId, false).getReference();
    }

    /** Reference and status by invoice id for display (ids of other workspaces are silently absent). */
    @Transactional(readOnly = true)
    public Map<UUID, InvoiceRef> references(UUID workspaceId, Collection<UUID> invoiceIds) {
        if (invoiceIds.isEmpty()) {
            return Map.of();
        }
        return invoices.findByWorkspaceIdAndIdIn(workspaceId, invoiceIds).stream()
                .collect(Collectors.toMap(InvoiceEntity::getId,
                        i -> new InvoiceRef(i.getId(), i.getReference(), i.getStatus().name())));
    }

    public record InvoiceRef(UUID id, String reference, String status) {
    }

    /** Locks the invoice ({@code FOR UPDATE}); it must be a draft (WF-62). Call after locking its order. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MatchableInvoice lockDraft(UUID workspaceId, UUID invoiceId) {
        InvoiceEntity i = load(workspaceId, invoiceId, true);
        if (i.getStatus() != InvoiceStatus.DRAFT) {
            throw ApiException.conflict("INVALID_STATE",
                    "Only a draft invoice can be matched or submitted; the last result of a submitted invoice is frozen.");
        }
        return new MatchableInvoice(i.getId(), i.getReference(), i.getSupplierId(), i.getPurchaseOrderId(),
                i.getCurrency().name(), i.getSupplierInvoiceNumberNormalized(), i.getSubtotalAmount(),
                i.getTaxAmount(), i.getTotalAmount(), i.getRevision(), i.getVersion(), i.getMatchStatus(),
                i.getItems().stream()
                        .map(item -> new MatchableLine(item.getLineNumber(), item.getId(),
                                item.getPurchaseOrderItemId(), item.getQuantity(), item.getUnitPrice(),
                                item.getLineAmount()))
                        .toList());
    }

    /** Quantity per PO line billed on other submitted invoices (pending approval or later). */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, BigDecimal> billedElsewhere(UUID workspaceId, Collection<UUID> poItemIds, UUID invoiceId) {
        if (poItemIds.isEmpty()) {
            return Map.of();
        }
        return invoices.sumBilledByWorkspaceIdAndPurchaseOrderItems(workspaceId, poItemIds, invoiceId, RESERVING)
                .stream()
                .collect(Collectors.toMap(BilledQuantity::getPurchaseOrderItemId, BilledQuantity::getQuantity));
    }

    /** References of other non-rejected invoices with the same supplier and normalised number (M10). */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> duplicateReferences(UUID workspaceId, MatchableInvoice invoice) {
        return invoices.findPossibleDuplicatesByWorkspaceId(workspaceId, invoice.supplierId(),
                invoice.normalizedNumber(), invoice.id()).stream().map(InvoiceEntity::getReference).toList();
    }

    /** Stores the run's outcome on the locked draft; returns the previous match status. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MatchStatus recordMatchStatus(UUID workspaceId, UUID invoiceId, boolean matched) {
        InvoiceEntity invoice = load(workspaceId, invoiceId, false);
        MatchStatus previous = invoice.getMatchStatus();
        invoice.recordMatchStatus(matched ? MatchStatus.MATCHED : MatchStatus.EXCEPTION, clock.instant());
        invoices.saveAndFlush(invoice);
        return previous;
    }

    /** WF-24: a receipt on an order makes the latest result of its drafts outdated (same transaction). */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onGoodsReceived(GoodsReceivedEvent event) {
        invoices.markOutdatedByWorkspaceIdAndPurchaseOrderId(event.workspaceId(), event.purchaseOrderId());
    }

    private InvoiceEntity load(UUID workspaceId, UUID invoiceId, boolean lock) {
        return (lock ? invoices.findForUpdateByWorkspaceIdAndId(workspaceId, invoiceId)
                : invoices.findByWorkspaceIdAndId(workspaceId, invoiceId))
                .orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    public record MatchableInvoice(UUID id, String reference, UUID supplierId, UUID purchaseOrderId, String currency,
            String normalizedNumber, BigDecimal subtotalAmount, BigDecimal taxAmount, BigDecimal totalAmount,
            int revision, long version, MatchStatus matchStatus, List<MatchableLine> lines) {
    }

    public record MatchableLine(int lineNumber, UUID invoiceItemId, UUID purchaseOrderItemId, BigDecimal quantity,
            BigDecimal unitPrice, BigDecimal lineAmount) {
    }
}
