package com.finpilot.invoice.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.finpilot.common.web.ApiException;
import com.finpilot.invoice.api.InvoiceResponses.DocumentResponse;
import com.finpilot.invoice.application.InvoiceDocumentService;
import com.finpilot.invoice.application.InvoiceDocumentService.DocumentContent;
import com.finpilot.security.DemoPrincipal;

/**
 * Invoice document endpoints (docs/api-design.md §3.6, security-design §10). Upload is multipart ({@code file});
 * downloads and previews are served only through these authenticated, workspace-scoped endpoints:
 * <ul>
 *   <li>{@code /content}: {@code Content-Disposition: attachment};</li>
 *   <li>{@code /preview}: {@code inline} with {@code Content-Security-Policy: sandbox} (no scripts, no same-origin
 *       access, BD-17); the only response that may be framed, and only by this site.</li>
 * </ul>
 * Both send the type detected at upload, {@code nosniff}, and {@code no-store}.
 */
@RestController
@RequestMapping("/api/v1/invoices/{invoiceId}/documents")
public class InvoiceDocumentController {

    private final InvoiceDocumentService documents;

    public InvoiceDocumentController(InvoiceDocumentService documents) {
        this.documents = documents;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID invoiceId, @RequestParam("file") MultipartFile file) {
        byte[] content;
        try {
            content = file.getBytes();
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        DocumentResponse created = DocumentResponse.from(
                documents.upload(principal, invoiceId, file.getOriginalFilename(), content));
        return ResponseEntity.created(URI.create("/api/v1/invoices/" + invoiceId + "/documents/" + created.id()
                + "/content")).body(created);
    }

    @GetMapping("/{documentId}/content")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID invoiceId, @PathVariable UUID documentId) {
        DocumentContent content = documents.content(principal, invoiceId, documentId);
        return serve(content, ContentDisposition.attachment());
    }

    @GetMapping("/{documentId}/preview")
    public ResponseEntity<byte[]> preview(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID invoiceId, @PathVariable UUID documentId) {
        DocumentContent content = documents.content(principal, invoiceId, documentId);
        return serve(content, ContentDisposition.inline());
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID invoiceId, @PathVariable UUID documentId) {
        documents.remove(principal, invoiceId, documentId);
        return ResponseEntity.noContent().build();
    }

    /** The only way uploaded bytes leave the server (also used for documents waiting for extraction review). */
    public static ResponseEntity<byte[]> serve(DocumentContent content, ContentDisposition.Builder disposition) {
        MediaType type = MediaType.parseMediaType(content.mediaType());
        if (!type.equals(MediaType.APPLICATION_PDF) && !type.equals(MediaType.IMAGE_PNG)
                && !type.equals(MediaType.IMAGE_JPEG)) {
            // Defence in depth: the database CHECK already allows only these three.
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE",
                    "This document type cannot be served.");
        }
        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(content.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        disposition.filename(content.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'; img-src 'self'; "
                        + "object-src 'self'; frame-ancestors 'self'")
                .header("Cross-Origin-Resource-Policy", "same-origin")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(content.bytes());
    }
}
