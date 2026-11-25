package com.finpilot.ai.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.ai.application.ExtractionStore.Run;
import com.finpilot.ai.application.ExtractionStore.StoredField;
import com.finpilot.ai.domain.ConsistencyChecks;
import com.finpilot.ai.domain.ExtractionSchema;
import com.finpilot.ai.domain.FieldReview;
import com.finpilot.ai.provider.ExtractionProvider;
import com.finpilot.ai.provider.ExtractionProvider.Answer;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.ai.provider.SampleDocuments;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.common.storage.StorageTransactions;
import com.finpilot.common.web.ApiException;
import com.finpilot.config.AiProperties;
import com.finpilot.config.DocumentProperties;
import com.finpilot.demo.application.ActorDirectory;
import com.finpilot.demo.application.ActorDirectory.ActorName;
import com.finpilot.invoice.application.InvoiceDocumentService;
import com.finpilot.invoice.application.InvoiceDocumentService.DocumentContent;
import com.finpilot.invoice.application.InvoiceMatching;
import com.finpilot.invoice.application.InvoiceMatching.InvoiceRef;
import com.finpilot.invoice.application.InvoiceService;
import com.finpilot.invoice.application.InvoiceService.ImportedDraft;
import com.finpilot.invoice.domain.DocumentFiles;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.purchaseorder.application.PurchaseOrderDirectory;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;
import com.finpilot.supplier.application.SupplierDirectory;

import jakarta.annotation.PreDestroy;

/**
 * Reading an uploaded invoice (BR-13, security-design §13): upload → read → <b>human review</b> → draft.
 *
 * <p>{@link #start} never holds a database transaction (or connection) while it waits for the provider:
 * <ol>
 *   <li>transaction: reserve quota and budget, store the file and a PENDING run, audit;</li>
 *   <li>call the provider on its own thread with a hard time limit;</li>
 *   <li>transaction: store the schema-validated fields, or a safe failure, and the real usage.</li>
 * </ol>
 * Nothing becomes an invoice until {@link #confirm}, where the human sends the complete invoice and it passes the same
 * rules as manual entry. The provider's output never reaches matching or approval.
 */
@Service
public class ExtractionService {

    static final String ENTITY_TYPE = "AI_EXTRACTION";

    private static final Logger log = LoggerFactory.getLogger(ExtractionService.class);

    private final Optional<ExtractionProvider> provider;
    private final SampleDocuments samples;
    private final ExtractionStore store;
    private final AiUsage usage;
    private final DocumentStorage storage;
    private final InvoiceService invoices;
    private final InvoiceMatching invoiceRefs;
    private final SupplierDirectory suppliers;
    private final PurchaseOrderDirectory orders;
    private final ActorDirectory actors;
    private final AuditService audit;
    private final AiProperties properties;
    private final DocumentProperties documentProperties;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ExtractionService(ObjectProvider<ExtractionProvider> provider, SampleDocuments samples,
            ExtractionStore store, AiUsage usage, DocumentStorage storage, InvoiceService invoices,
            InvoiceMatching invoiceRefs, SupplierDirectory suppliers, PurchaseOrderDirectory orders,
            ActorDirectory actors, AuditService audit, AiProperties properties,
            DocumentProperties documentProperties, TransactionTemplate tx, Clock clock) {
        this.provider = Optional.ofNullable(provider.getIfAvailable());
        this.samples = samples;
        this.store = store;
        this.usage = usage;
        this.storage = storage;
        this.invoices = invoices;
        this.invoiceRefs = invoiceRefs;
        this.suppliers = suppliers;
        this.orders = orders;
        this.actors = actors;
        this.audit = audit;
        this.properties = properties;
        this.documentProperties = documentProperties;
        this.tx = tx;
        this.clock = clock;
        this.slots = new Semaphore(properties.maxConcurrent());
    }

    @PreDestroy
    void shutDown() {
        executor.shutdownNow();
    }

    // --- reading ---

    /** What the screen needs to know before uploading. */
    @Transactional(readOnly = true)
    public Options options(DemoPrincipal principal) {
        return new Options(provider.isPresent(), provider.map(ExtractionProvider::simulated).orElse(false),
                usage.remainingExtractions(principal.workspaceId()),
                provider.filter(ExtractionProvider::simulated).isEmpty() ? List.of()
                        : samples.all().stream().map(s -> new SampleView(s.id(), s.title(), s.description())).toList());
    }

    @PreAuthorize(Roles.AP_CLERK)
    public View startSample(DemoPrincipal principal, String sampleId) {
        SampleDocuments.Sample sample = provider.filter(ExtractionProvider::simulated)
                .flatMap(p -> samples.byId(sampleId))
                .orElseThrow(() -> ApiException.notFound("Sample document"));
        return start(principal, sample.filename(), sample.content());
    }

    @PreAuthorize(Roles.AP_CLERK)
    public View start(DemoPrincipal principal, String originalFilename, byte[] content) {
        String mediaType = InvoiceDocumentService.requireAcceptable(content, documentProperties.maxBytes());
        ExtractionProvider reader = provider.orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "AI_UNAVAILABLE", "Document reading is not available. Enter the invoice manually."));
        if (!slots.tryAcquire()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BUSY",
                    "Too many documents are being read right now. Try again in a moment or enter the invoice manually.");
        }
        try {
            UUID runId = UUID.randomUUID();
            Started started = tx.execute(status -> begin(principal, reader, runId, originalFilename, mediaType,
                    content));
            if (started.rejected() != null) {
                // Thrown after the commit, so the rejected attempt stays recorded.
                throw quotaExceeded(started.rejected());
            }
            Result result = call(reader, content, mediaType);
            tx.executeWithoutResult(status -> finish(principal.workspaceId(), runId, started, result));
            return get(principal, runId);
        }
        finally {
            slots.release();
        }
    }

    private Started begin(DemoPrincipal principal, ExtractionProvider reader, UUID runId, String originalFilename,
            String mediaType, byte[] content) {
        UUID workspace = principal.workspaceId();
        AiUsage.Reservation reservation = usage.reserveExtraction(workspace, reader.name(), reader.model(),
                reader.maxCostUsd());
        if (reservation.rejected() != null) {
            return new Started(null, null, null, reservation.rejected());
        }
        Instant now = clock.instant();
        String filename = DocumentFiles.sanitizeFilename(originalFilename);
        String key = DocumentStorage.newKey(workspace);
        UUID documentId = UUID.randomUUID();
        storage.put(key, content);
        StorageTransactions.deleteOnRollback(storage, key);
        store.insertDocument(workspace, documentId, key, filename, mediaType, content.length,
                InvoiceDocumentService.sha256(content), principal.actorId(), now);
        store.insertRun(workspace, runId, documentId, reader.name(), reader.model(), principal.actorId(), now);
        audit.record(AuditActor.of(principal), AuditEvent.of("AI_EXTRACTION_REQUESTED", ENTITY_TYPE)
                .entity(runId, label(filename))
                .summary("Reading of \"" + label(filename) + "\" requested ("
                        + (reader.simulated() ? "demo reader, no AI" : reader.name() + " " + reader.model()) + ")")
                .build());
        return new Started(documentId, key, reservation.id(), null);
    }

    private Result call(ExtractionProvider reader, byte[] content, String mediaType) {
        long start = System.nanoTime();
        Future<Answer> future = executor.submit(() -> reader.extract(content.clone(), mediaType));
        try {
            Answer answer = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            return read(answer, elapsedMs(start));
        }
        catch (TimeoutException ex) {
            future.cancel(true);
            return Result.failure("TIMED_OUT", "TIMEOUT",
                    "Reading took too long. Enter the invoice manually or try again.", null, elapsedMs(start));
        }
        catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return Result.failure("TIMED_OUT", "INTERRUPTED",
                    "Reading was interrupted. Enter the invoice manually or try again.", null, elapsedMs(start));
        }
        catch (ExecutionException ex) {
            if (ex.getCause() instanceof ProviderException problem) {
                return failure(problem, elapsedMs(start));
            }
            // Only the type: a provider's message could contain document text.
            log.warn("ai.extraction.failed provider={} cause={}", reader.name(), ex.getCause().getClass().getName());
            return Result.failure("FAILED", "PROVIDER_ERROR",
                    "The document could not be read. Enter the invoice manually or try again.", null,
                    elapsedMs(start));
        }
    }

    private static Result read(Answer answer, long latencyMs) {
        try {
            return new Result("SUCCEEDED", null, null, ExtractionSchema.parse(answer.json()), answer.usage(),
                    latencyMs);
        }
        catch (ExtractionSchema.InvalidAnswerException ex) {
            log.warn("ai.extraction.schema-invalid detail={}", ex.getMessage());
            return Result.failure("FAILED", "SCHEMA_INVALID",
                    "The reading was not usable. Enter the invoice manually or try again.", answer.usage(), latencyMs);
        }
    }

    private static Result failure(ProviderException problem, long latencyMs) {
        return switch (problem.reason()) {
            case NOT_A_SAMPLE -> Result.failure("FAILED", "NOT_A_SAMPLE",
                    "The demo reader only knows the sample documents. Enter this invoice manually.",
                    problem.usage(), latencyMs);
            case REFUSED -> Result.failure("FAILED", "REFUSED",
                    "The reader declined this document. Enter the invoice manually.", problem.usage(), latencyMs);
            case TRUNCATED -> Result.failure("FAILED", "TRUNCATED",
                    "The reading was incomplete. Enter the invoice manually.", problem.usage(), latencyMs);
            case TOO_LONG -> Result.failure("FAILED", "TOO_LONG",
                    "The document is too long to read. Enter the invoice manually.", problem.usage(), latencyMs);
            case UNREADABLE -> Result.failure("FAILED", "UNREADABLE",
                    "The reader could not process this document (damaged or password protected?). Enter it manually.",
                    problem.usage(), latencyMs);
            case UNAVAILABLE -> Result.failure("FAILED", "AI_UNAVAILABLE",
                    "Document reading is not available right now. Enter the invoice manually.", problem.usage(),
                    latencyMs);
        };
    }

    private void finish(UUID workspace, UUID runId, Started started, Result result) {
        Instant now = clock.instant();
        if (result.fields() != null) {
            store.succeed(workspace, runId, checked(workspace, result.fields(), now), now);
            usage.complete(started.usageId(), "SUCCEEDED", result.usage(), result.latencyMs());
            return;
        }
        store.fail(workspace, runId, result.status(), result.errorCode(), result.message(), now);
        if (result.usage() != null) {
            usage.complete(started.usageId(), "FAILED", result.usage(), result.latencyMs());
        }
        else {
            // The call may still be billed, so its reserved worst-case cost stays counted.
            usage.endedWithUnknownUsage(started.usageId(), result.status(), result.latencyMs());
        }
        removeContent(workspace, started.documentId(), started.storageKey(), now);
    }

    /** Confidence can only go down here: a reading that contradicts itself or our records must be looked at. */
    private List<ExtractionSchema.Field> checked(UUID workspace, List<ExtractionSchema.Field> fields, Instant now) {
        String supplier = value(fields, "supplierName");
        String order = value(fields, "purchaseOrderNumber");
        return ConsistencyChecks.apply(fields, new ConsistencyChecks.KnownRecords(
                supplier == null || suppliers.existsNamed(workspace, supplier),
                order == null || orders.existsNumbered(workspace, order)),
                now.atZone(ZoneOffset.UTC).toLocalDate());
    }

    private static String value(List<ExtractionSchema.Field> fields, String path) {
        return fields.stream().filter(f -> f.path().equals(path)).map(ExtractionSchema.Field::value)
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    // --- review ---

    /**
     * The human's decision to turn a reading into a draft. {@code draft} is the complete, possibly corrected invoice;
     * it passes the same rules as manual entry, gets the document attached, and every read value is recorded as
     * accepted, corrected or rejected by comparison.
     */
    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public View confirm(DemoPrincipal principal, UUID id, InvoiceDraft draft) {
        UUID workspace = principal.workspaceId();
        Run run = lockUnreviewed(workspace, id);
        if (!run.status().equals("SUCCEEDED")) {
            throw ApiException.conflict("INVALID_STATE", "Only a successful reading can be confirmed.");
        }
        byte[] content = content(run);
        ImportedDraft created = invoices.createFromExtraction(principal, draft, run.filename(), content);

        Map<String, String> confirmed = FieldReview.confirmedValues(draft, created.supplierName(),
                created.poNumber());
        int accepted = 0;
        int corrected = 0;
        int rejected = 0;
        for (StoredField field : store.fields(workspace, Set.of(id)).getOrDefault(id, List.of())) {
            FieldReview.Outcome outcome = FieldReview.review(field.path(), field.value(),
                    confirmed.get(field.path()));
            store.reviewField(workspace, field.id(), outcome);
            switch (outcome.state()) {
                case ACCEPTED -> accepted++;
                case CORRECTED -> corrected++;
                case REJECTED -> rejected++;
            }
        }
        Instant now = clock.instant();
        store.reviewed(workspace, id, "CONFIRMED", created.id(), principal.actorId(), now);
        removeContent(workspace, run.documentId(), run.storageKey(), now); // the draft has its own copy
        audit.record(AuditActor.of(principal), AuditEvent.of("AI_EXTRACTION_CONFIRMED", ENTITY_TYPE)
                .entity(id, label(run.filename()))
                .summary("Reading of \"" + label(run.filename()) + "\" confirmed as " + created.reference() + " ("
                        + accepted + " values accepted, " + corrected + " corrected, " + rejected + " rejected)")
                .change("invoice", null, created.reference())
                .build());
        return view(workspace, store.find(workspace, id).orElseThrow());
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public View discard(DemoPrincipal principal, UUID id) {
        UUID workspace = principal.workspaceId();
        Run run = lockUnreviewed(workspace, id);
        Instant now = clock.instant();
        store.reviewed(workspace, id, "DISCARDED", null, principal.actorId(), now);
        removeContent(workspace, run.documentId(), run.storageKey(), now);
        audit.record(AuditActor.of(principal), AuditEvent.of("AI_EXTRACTION_DISCARDED", ENTITY_TYPE)
                .entity(id, label(run.filename()))
                .summary("Reading of \"" + label(run.filename()) + "\" discarded; no invoice was created")
                .build());
        return view(workspace, store.find(workspace, id).orElseThrow());
    }

    private Run lockUnreviewed(UUID workspace, UUID id) {
        Run run = store.findForUpdate(workspace, id).orElseThrow(() -> ApiException.notFound("Extraction"));
        if (!run.reviewStatus().equals("NOT_REVIEWED")) {
            throw ApiException.conflict("INVALID_STATE", "This reading was already "
                    + run.reviewStatus().toLowerCase() + ".");
        }
        if (run.status().equals("PENDING")) {
            throw ApiException.conflict("INVALID_STATE", "This document is still being read.");
        }
        return run;
    }

    // --- views ---

    @Transactional
    public Page<View> list(DemoPrincipal principal, String reviewStatus, Pageable pageable) {
        UUID workspace = principal.workspaceId();
        giveUpStale(workspace);
        Page<Run> page = store.list(workspace, reviewStatus, pageable);
        Map<UUID, View> views = views(workspace, page.getContent());
        return page.map(run -> views.get(run.id()));
    }

    @Transactional
    public View get(DemoPrincipal principal, UUID id) {
        UUID workspace = principal.workspaceId();
        giveUpStale(workspace);
        return view(workspace, store.find(workspace, id).orElseThrow(() -> ApiException.notFound("Extraction")));
    }

    /** The uploaded document while it waits for review. */
    @Transactional(readOnly = true)
    public DocumentContent preview(DemoPrincipal principal, UUID id) {
        Run run = store.find(principal.workspaceId(), id).orElseThrow(() -> ApiException.notFound("Extraction"));
        return new DocumentContent(run.filename(), run.mediaType(), content(run));
    }

    private byte[] content(Run run) {
        if (!run.contentAvailable()) {
            throw ApiException.notFound("Document");
        }
        return storage.get(run.storageKey()).orElseThrow(() -> ApiException.notFound("Document"));
    }

    private void giveUpStale(UUID workspace) {
        // Twice the time limit: a call that is really running always ends (and is recorded) before that.
        store.giveUpStale(workspace, properties.timeout().multipliedBy(2).plus(Duration.ofSeconds(10)),
                clock.instant());
    }

    private void removeContent(UUID workspace, UUID documentId, String storageKey, Instant now) {
        store.contentRemoved(workspace, documentId, now);
        StorageTransactions.deleteAfterCommit(storage, List.of(storageKey));
    }

    private View view(UUID workspace, Run run) {
        return views(workspace, List.of(run)).get(run.id());
    }

    private Map<UUID, View> views(UUID workspace, List<Run> runs) {
        Set<UUID> actorIds = new HashSet<>();
        Set<UUID> invoiceIds = new HashSet<>();
        Set<UUID> runIds = new HashSet<>();
        for (Run run : runs) {
            runIds.add(run.id());
            actorIds.add(run.requestedByActorId());
            if (run.reviewedByActorId() != null) {
                actorIds.add(run.reviewedByActorId());
            }
            if (run.invoiceId() != null) {
                invoiceIds.add(run.invoiceId());
            }
        }
        Map<UUID, ActorName> names = actors.names(workspace, actorIds);
        Map<UUID, InvoiceRef> refs = invoiceRefs.references(workspace, invoiceIds);
        Map<UUID, List<StoredField>> fields = store.fields(workspace, runIds);
        Map<UUID, View> views = new java.util.HashMap<>();
        for (Run run : runs) {
            InvoiceRef invoice = run.invoiceId() == null ? null : refs.get(run.invoiceId());
            views.put(run.id(), new View(run.id(), run.filename(), run.mediaType(), run.sizeBytes(), run.provider(),
                    run.model(), run.provider().equals("demo"), run.status(), run.reviewStatus(), run.errorCode(),
                    run.errorMessage(), name(names, run.requestedByActorId()),
                    name(names, run.reviewedByActorId()), run.createdAt(), run.reviewedAt(), run.contentAvailable(),
                    invoice == null ? null : invoice.id(), invoice == null ? null : invoice.reference(),
                    fields.getOrDefault(run.id(), List.of()).stream()
                            .sorted(Comparator.comparingInt(f -> ExtractionSchema.order(f.path())))
                            .map(f -> new FieldView(f.path(), f.value(), f.confidence(),
                                    confidenceLevel(f.value(), f.confidence()), f.reviewState(), f.correctedValue()))
                            .toList()));
        }
        return views;
    }

    /** Words instead of a number the visitor cannot judge; anything without a value or score is UNKNOWN. */
    static String confidenceLevel(String value, BigDecimal confidence) {
        if (value == null || confidence == null) {
            return "UNKNOWN";
        }
        if (confidence.compareTo(new BigDecimal("0.9")) >= 0) {
            return "HIGH";
        }
        return confidence.compareTo(new BigDecimal("0.7")) >= 0 ? "MEDIUM" : "LOW";
    }

    private static String name(Map<UUID, ActorName> names, UUID id) {
        ActorName name = id == null ? null : names.get(id);
        return name == null ? null : name.displayName();
    }

    /** Filenames can be 255 characters; audit labels hold 80. */
    private static String label(String filename) {
        return filename.length() <= 80 ? filename : filename.substring(0, 79) + "…";
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static ApiException quotaExceeded(AiUsage.Limit limit) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AI_QUOTA_EXCEEDED", limit == AiUsage.Limit.WORKSPACE
                ? "This demo has used all its document readings. Enter the invoice manually."
                : "The demo's document readings for today are used up. Enter the invoice manually.");
    }

    private record Started(UUID documentId, String storageKey, UUID usageId, AiUsage.Limit rejected) {
    }

    /** {@code usage} null = unknown, so the reserved worst case stays counted. */
    private record Result(String status, String errorCode, String message, List<ExtractionSchema.Field> fields,
            Usage usage, long latencyMs) {

        static Result failure(String status, String code, String message, Usage usage, long latencyMs) {
            return new Result(status, code, message, null, usage, latencyMs);
        }
    }

    public record SampleView(String id, String title, String description) {
    }

    public record Options(boolean available, boolean simulated, int remaining, List<SampleView> samples) {
    }

    public record FieldView(String path, String value, BigDecimal confidence, String confidenceLevel,
            String reviewState, String correctedValue) {
    }

    public record View(UUID id, String filename, String mediaType, long sizeBytes, String provider, String model,
            boolean simulated, String status, String reviewStatus, String errorCode, String errorMessage,
            String requestedBy, String reviewedBy, Instant createdAt, Instant reviewedAt, boolean documentAvailable,
            UUID invoiceId, String invoiceReference, List<FieldView> fields) {
    }
}
