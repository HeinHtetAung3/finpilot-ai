package com.finpilot.invoice.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.common.storage.StorageTransactions;
import com.finpilot.common.web.ApiException;
import com.finpilot.config.DocumentProperties;
import com.finpilot.invoice.domain.DocumentFiles;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.persistence.InvoiceDocumentEntity;
import com.finpilot.invoice.persistence.InvoiceDocumentRepository;
import com.finpilot.invoice.persistence.InvoiceEntity;
import com.finpilot.invoice.persistence.InvoiceRepository;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.Roles;

/**
 * Invoice documents (BR-06, security-design §10). Uploads attach synthetic PDFs or images to a <b>draft</b>: the type
 * is verified by magic bytes, size and count are capped, identical files are rejected, and the bytes go to
 * {@link DocumentStorage} under a random key. Reads are workspace-scoped like every other access. Contents are never
 * logged or audited — the audit records only the sanitised name, type and size.
 */
@Service
public class InvoiceDocumentService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceDocumentService.class);
    private static final Map<String, String> TYPE_LABELS = Map.of(
            DocumentFiles.PDF, "PDF", DocumentFiles.PNG, "PNG", DocumentFiles.JPEG, "JPEG");

    private final InvoiceRepository invoices;
    private final InvoiceDocumentRepository documents;
    private final DocumentStorage storage;
    private final DocumentProperties properties;
    private final AuditService audit;
    private final Clock clock;

    public InvoiceDocumentService(InvoiceRepository invoices, InvoiceDocumentRepository documents,
            DocumentStorage storage, DocumentProperties properties, AuditService audit, Clock clock) {
        this.invoices = invoices;
        this.documents = documents;
        this.storage = storage;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public DocumentView upload(DemoPrincipal principal, UUID invoiceId, String originalFilename, byte[] content) {
        UUID workspace = principal.workspaceId();
        // Row lock: two parallel uploads cannot both pass the "at most N documents" check.
        InvoiceEntity invoice = invoices.findForUpdateByWorkspaceIdAndId(workspace, invoiceId)
                .orElseThrow(() -> ApiException.notFound("Invoice"));
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw ApiException.conflict("INVALID_STATE", "Documents can only be attached to a draft invoice.");
        }
        String mediaType = requireAcceptable(content, properties.maxBytes());

        List<InvoiceDocumentEntity> existing =
                documents.findByWorkspaceIdAndInvoiceIdOrderByUploadedAtAsc(workspace, invoiceId);
        if (existing.size() >= properties.maxPerInvoice()) {
            throw ApiException.conflict("DOCUMENT_LIMIT_REACHED",
                    "An invoice can have at most " + properties.maxPerInvoice() + " documents.");
        }
        byte[] hash = sha256(content);
        if (existing.stream().anyMatch(d -> Arrays.equals(d.getSha256(), hash))) {
            throw ApiException.conflict("DUPLICATE_DOCUMENT", "This file is already attached to the invoice.");
        }

        String filename = DocumentFiles.sanitizeFilename(originalFilename);
        String key = DocumentStorage.newKey(workspace);
        storage.put(key, content);
        StorageTransactions.deleteOnRollback(storage, key);
        InvoiceDocumentEntity document = documents.saveAndFlush(InvoiceDocumentEntity.create(workspace, invoiceId,
                key, filename, mediaType, content.length, hash, principal.actorId(), clock.instant()));

        audit.record(AuditActor.of(principal), AuditEvent.of("INVOICE_DOCUMENT_ATTACHED", InvoiceService.ENTITY_TYPE)
                .entity(invoice.getId(), invoice.getReference())
                .summary("Document \"" + filename + "\" attached to " + invoice.getReference() + " ("
                        + TYPE_LABELS.get(mediaType) + ", " + sizeLabel(content.length) + ")")
                .build());
        return view(document);
    }

    /** The size and type rules of every upload (BD-11); returns the type decided by magic bytes. */
    public static String requireAcceptable(byte[] content, long maxBytes) {
        if (content.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "The uploaded file is empty.");
        }
        if (content.length > maxBytes) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
                    "Documents can be at most " + maxBytes / (1024 * 1024) + " MB.");
        }
        return DocumentFiles.detectMediaType(content).orElseThrow(() ->
                new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE",
                        "Only PDF, PNG and JPEG files are accepted (checked by file content, not by name)."));
    }

    /** Document metadata of an invoice (detail page). */
    @Transactional(readOnly = true)
    public List<DocumentView> list(UUID workspaceId, UUID invoiceId) {
        return documents.findByWorkspaceIdAndInvoiceIdOrderByUploadedAtAsc(workspaceId, invoiceId).stream()
                .map(InvoiceDocumentService::view)
                .toList();
    }

    /** The stored bytes for download or preview; 404 for unknown ids or other workspaces' documents. */
    @Transactional(readOnly = true)
    public DocumentContent content(DemoPrincipal principal, UUID invoiceId, UUID documentId) {
        InvoiceDocumentEntity document = load(principal, invoiceId, documentId);
        byte[] bytes = storage.get(document.getStorageKey()).orElseThrow(() -> {
            log.warn("documents.storage.missing count=1");
            return ApiException.notFound("Document");
        });
        return new DocumentContent(document.getOriginalFilename(), document.getMediaType(), bytes);
    }

    @Transactional
    @PreAuthorize(Roles.AP_CLERK)
    public void remove(DemoPrincipal principal, UUID invoiceId, UUID documentId) {
        UUID workspace = principal.workspaceId();
        InvoiceEntity invoice = invoices.findForUpdateByWorkspaceIdAndId(workspace, invoiceId)
                .orElseThrow(() -> ApiException.notFound("Invoice"));
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw ApiException.conflict("INVALID_STATE", "Documents of a submitted invoice cannot be removed.");
        }
        InvoiceDocumentEntity document = load(principal, invoiceId, documentId);
        documents.deleteByWorkspaceIdAndInvoiceIdAndId(workspace, invoiceId, documentId);
        StorageTransactions.deleteAfterCommit(storage, List.of(document.getStorageKey()));
        audit.record(AuditActor.of(principal), AuditEvent.of("INVOICE_DOCUMENT_REMOVED", InvoiceService.ENTITY_TYPE)
                .entity(invoice.getId(), invoice.getReference())
                .summary("Document \"" + document.getOriginalFilename() + "\" removed from " + invoice.getReference())
                .build());
    }

    /** Discarding a draft removes its documents too (rows now, files after the commit). */
    @Transactional(propagation = Propagation.MANDATORY)
    void removeAllOfDraft(UUID workspaceId, UUID invoiceId) {
        List<String> keys = documents.findByWorkspaceIdAndInvoiceIdOrderByUploadedAtAsc(workspaceId, invoiceId)
                .stream().map(InvoiceDocumentEntity::getStorageKey).toList();
        documents.deleteByWorkspaceIdAndInvoiceId(workspaceId, invoiceId);
        StorageTransactions.deleteAfterCommit(storage, keys);
    }

    private InvoiceDocumentEntity load(DemoPrincipal principal, UUID invoiceId, UUID documentId) {
        return documents.findByWorkspaceIdAndInvoiceIdAndId(principal.workspaceId(), invoiceId, documentId)
                .orElseThrow(() -> ApiException.notFound("Document"));
    }

    private static DocumentView view(InvoiceDocumentEntity d) {
        return new DocumentView(d.getId(), d.getOriginalFilename(), d.getMediaType(), d.getSizeBytes(),
                d.getUploadedAt());
    }

    private static String sizeLabel(long bytes) {
        return bytes < 1024 ? bytes + " B" : bytes < 1024 * 1024 ? (bytes / 1024) + " KB"
                : String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    public static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record DocumentView(UUID id, String filename, String mediaType, long sizeBytes,
            java.time.Instant uploadedAt) {
    }

    public record DocumentContent(String filename, String mediaType, byte[] bytes) {
    }
}
