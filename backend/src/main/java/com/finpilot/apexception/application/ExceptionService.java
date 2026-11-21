package com.finpilot.apexception.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.apexception.persistence.ApExceptionEntity;
import com.finpilot.apexception.persistence.ApExceptionEventEntity;
import com.finpilot.apexception.persistence.ApExceptionEventRepository;
import com.finpilot.apexception.persistence.ApExceptionEventRepository.NoteCount;
import com.finpilot.apexception.persistence.ApExceptionRepository;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.web.ApiException;
import com.finpilot.demo.application.ActorDirectory;
import com.finpilot.invoice.application.InvoiceMatching;
import com.finpilot.invoice.application.InvoiceMatching.InvoiceRef;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;

/**
 * The AP exception work queue (BR-08, business-workflows §3.5). Reading is open to every identity; clerks document
 * their investigation with notes (WF-43). There is deliberately no resolve operation: an exception clears when the
 * data is corrected and a matching run no longer finds it (WF-41).
 */
@Service
public class ExceptionService {

    public static final Set<String> CODES = Set.of("PO_NOT_FOUND", "PO_NOT_ISSUED", "SUPPLIER_MISMATCH",
            "CURRENCY_MISMATCH", "LINE_NOT_FOUND", "MISSING_GOODS_RECEIPT", "QUANTITY_EXCEEDS_RECEIPTS",
            "UNIT_PRICE_MISMATCH", "TOTAL_MISMATCH", "DUPLICATE_INVOICE");
    static final String ENTITY_TYPE = "AP_EXCEPTION";

    private final ApExceptionRepository exceptions;
    private final ApExceptionEventRepository events;
    private final InvoiceMatching invoices;
    private final ActorDirectory actors;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public ExceptionService(ApExceptionRepository exceptions, ApExceptionEventRepository events,
            InvoiceMatching invoices, ActorDirectory actors, AuditService audit, JdbcClient jdbc, Clock clock) {
        this.exceptions = exceptions;
        this.events = events;
        this.invoices = invoices;
        this.actors = actors;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @param status {@code OPEN}, {@code RESOLVED} or {@code null} for both */
    @Transactional(readOnly = true)
    public Page<Summary> list(DemoPrincipal principal, String status, String code, UUID invoiceId,
            Pageable pageable) {
        UUID workspace = principal.workspaceId();
        Set<String> statuses = status == null ? Set.of(ApExceptionEntity.OPEN, ApExceptionEntity.RESOLVED)
                : Set.of(status);
        Set<String> codes = code == null ? CODES : Set.of(code);
        Page<ApExceptionEntity> page = invoiceId == null
                ? exceptions.findByWorkspaceIdFiltered(workspace, statuses, codes, pageable)
                : exceptions.findByWorkspaceIdAndInvoiceIdFiltered(workspace, invoiceId, statuses, codes, pageable);
        List<ApExceptionEntity> content = page.getContent();
        Map<UUID, InvoiceRef> refs = invoices.references(workspace,
                content.stream().map(ApExceptionEntity::getInvoiceId).collect(Collectors.toSet()));
        Map<UUID, Long> notes = content.isEmpty() ? Map.of()
                : events.countNotesByWorkspaceIdAndExceptionIds(workspace,
                                content.stream().map(ApExceptionEntity::getId).toList()).stream()
                        .collect(Collectors.toMap(NoteCount::getExceptionId, NoteCount::getNotes));
        return page.map(e -> summary(e, refs.get(e.getInvoiceId()), notes.getOrDefault(e.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public Detail get(DemoPrincipal principal, UUID id) {
        return detail(principal.workspaceId(), load(principal, id));
    }

    /** WF-43: an audited investigation note (3–1000 characters), on open or resolved exceptions. */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public Detail addNote(DemoPrincipal principal, UUID id, String note) {
        ApExceptionEntity exception = load(principal, id);
        String text = note.strip();
        events.save(ApExceptionEventEntity.note(principal.workspaceId(), exception.getId(), principal.actorId(),
                text, clock.instant()));
        InvoiceRef invoice = invoices.references(principal.workspaceId(), Set.of(exception.getInvoiceId()))
                .get(exception.getInvoiceId());
        // The note text lives in the exception's timeline; the audit records the action, not the free text.
        audit.record(AuditActor.of(principal), AuditEvent.of("EXCEPTION_NOTE_ADDED", ENTITY_TYPE)
                .entity(exception.getId(), exception.getCode())
                .summary("Note added to " + exception.getCode() + " on " + invoice.reference() + " ("
                        + text.length() + " characters)")
                .build());
        return detail(principal.workspaceId(), exception);
    }

    private ApExceptionEntity load(DemoPrincipal principal, UUID id) {
        return exceptions.findByWorkspaceIdAndId(principal.workspaceId(), id)
                .orElseThrow(() -> ApiException.notFound("Exception"));
    }

    private Detail detail(UUID workspace, ApExceptionEntity e) {
        List<ApExceptionEventEntity> timeline =
                events.findByWorkspaceIdAndExceptionIdOrderByOccurredAtAscIdAsc(workspace, e.getId());
        Set<UUID> runIds = Stream.concat(timeline.stream().map(ApExceptionEventEntity::getMatchingRunId),
                        Stream.of(e.getOpenedByRunId(), e.getLastSeenRunId(), e.getResolvedByRunId()))
                .filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        Map<UUID, Integer> runNumbers = runNumbers(workspace, runIds);
        Map<UUID, ActorDirectory.ActorName> names = actors.names(workspace, timeline.stream()
                .map(ApExceptionEventEntity::getActorId).filter(Objects::nonNull).collect(Collectors.toSet()));
        InvoiceRef invoice = invoices.references(workspace, Set.of(e.getInvoiceId())).get(e.getInvoiceId());
        long noteCount = timeline.stream().filter(t -> "NOTE_ADDED".equals(t.getEventType())).count();
        List<Event> eventViews = timeline.stream().map(t -> {
            ActorDirectory.ActorName name = t.getActorId() == null ? null : names.get(t.getActorId());
            return new Event(t.getEventType(), t.getOccurredAt(),
                    name == null ? "Matching" : name.displayName(), name == null ? null : name.title(), t.getNote(),
                    t.getMatchingRunId() == null ? null : runNumbers.get(t.getMatchingRunId()));
        }).toList();
        return new Detail(summary(e, invoice, noteCount), runNumbers.get(e.getOpenedByRunId()),
                runNumbers.get(e.getLastSeenRunId()),
                e.getResolvedByRunId() == null ? null : runNumbers.get(e.getResolvedByRunId()),
                e.getResolutionType(), e.getPreviousExceptionId(), eventViews);
    }

    /** Run numbers for display ("opened by run 2"), read as values so this module does not depend on matching. */
    private Map<UUID, Integer> runNumbers(UUID workspace, Set<UUID> runIds) {
        if (runIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("SELECT id, run_number FROM matching_runs WHERE workspace_id = :ws AND id IN (:ids)")
                .param("ws", workspace)
                .param("ids", runIds)
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class), rs.getInt("run_number")))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static Summary summary(ApExceptionEntity e, InvoiceRef invoice, long notes) {
        return new Summary(e.getId(), e.getCode(), e.getSeverity(), e.getStatus(), e.getInvoiceId(),
                invoice == null ? null : invoice.reference(), invoice == null ? null : invoice.status(),
                e.getInvoiceLineNumber(), e.getPurchaseOrderLineNumber(), e.getExpectedValue(), e.getActualValue(),
                e.getMessage(), e.getOpenedAt(), e.getResolvedAt(), notes);
    }

    /** Rejects unknown filter values with the allowed set (400 INVALID_FILTER). */
    public static String requireOneOf(String name, String value, Set<String> allowed) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!allowed.contains(value)) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    name + " must be one of " + String.join(", ", Arrays.stream(allowed.toArray(String[]::new))
                            .sorted().toList()) + ".");
        }
        return value;
    }

    public record Summary(UUID id, String code, String severity, String status, UUID invoiceId,
            String invoiceReference, String invoiceStatus, Integer invoiceLineNumber,
            Integer purchaseOrderLineNumber, String expectedValue, String actualValue, String message,
            Instant openedAt, Instant resolvedAt, long noteCount) {
    }

    public record Event(String type, Instant occurredAt, String actorDisplayName, String actorTitle, String note,
            Integer runNumber) {
    }

    public record Detail(Summary exception, Integer openedByRun, Integer lastSeenRun, Integer resolvedByRun,
            String resolutionType, UUID previousExceptionId, List<Event> events) {
    }
}
