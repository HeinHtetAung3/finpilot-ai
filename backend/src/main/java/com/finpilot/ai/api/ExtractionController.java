package com.finpilot.ai.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.finpilot.ai.application.ExtractionService;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.invoice.api.InvoiceDocumentController;
import com.finpilot.invoice.api.InvoiceRequests.InvoiceRequest;
import com.finpilot.security.DemoPrincipal;

import jakarta.validation.Valid;

/**
 * Invoice extraction (docs/api-design.md §3.11): upload first, review, then confirm or discard. Uploading, confirming
 * and discarding need AP_CLERK (enforced in the service). A failed reading is a normal result ({@code status: FAILED}
 * with a safe message): manual entry always works.
 */
@RestController
@RequestMapping("/api/v1/extractions")
public class ExtractionController {

    private final ExtractionService extractions;

    public ExtractionController(ExtractionService extractions) {
        this.extractions = extractions;
    }

    @GetMapping("/options")
    public OptionsResponse options(@AuthenticationPrincipal DemoPrincipal principal) {
        ExtractionService.Options o = extractions.options(principal);
        return new OptionsResponse(o.available(), o.simulated(), o.remaining(), o.samples().stream()
                .map(s -> new SampleResponse(s.id(), s.title(), s.description())).toList());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExtractionResponse> start(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam("file") MultipartFile file) {
        byte[] content;
        try {
            content = file.getBytes();
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return created(extractions.start(principal, file.getOriginalFilename(), content));
    }

    @PostMapping("/samples/{sampleId}")
    public ResponseEntity<ExtractionResponse> startSample(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable String sampleId) {
        return created(extractions.startSample(principal, sampleId));
    }

    /** Newest first; {@code reviewStatus} narrows to one of NOT_REVIEWED, CONFIRMED, DISCARDED. */
    @GetMapping
    public PageResponse<ExtractionResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) String reviewStatus, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (reviewStatus != null && !Set.of("NOT_REVIEWED", "CONFIRMED", "DISCARDED").contains(reviewStatus)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    "reviewStatus must be one of NOT_REVIEWED, CONFIRMED, DISCARDED.");
        }
        return PageResponse.from(extractions.list(principal, reviewStatus,
                PageRequests.of(page, size, null, Map.of(), Sort.unsorted(), "id")), ExtractionResponse::from);
    }

    @GetMapping("/{id}")
    public ExtractionResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return ExtractionResponse.from(extractions.get(principal, id));
    }

    /** Inline and sandboxed like invoice document previews (BD-17); 404 once the reading was reviewed. */
    @GetMapping("/{id}/preview")
    public ResponseEntity<byte[]> preview(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return InvoiceDocumentController.serve(extractions.preview(principal, id), ContentDisposition.inline());
    }

    /** The body is the complete invoice as the human reviewed it: the same request as manual entry. */
    @PostMapping("/{id}/confirm")
    public ExtractionResponse confirm(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody InvoiceRequest request) {
        if (request.version() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "version must not be sent when confirming a reading.");
        }
        return ExtractionResponse.from(extractions.confirm(principal, id, request.toDraft()));
    }

    @PostMapping("/{id}/discard")
    public ExtractionResponse discard(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return ExtractionResponse.from(extractions.discard(principal, id));
    }

    private static ResponseEntity<ExtractionResponse> created(ExtractionService.View view) {
        return ResponseEntity.created(URI.create("/api/v1/extractions/" + view.id()))
                .body(ExtractionResponse.from(view));
    }

    public record SampleResponse(String id, String title, String description) {
    }

    /** {@code simulated}: fixed example results, not AI. */
    public record OptionsResponse(boolean available, boolean simulated, int remaining,
            List<SampleResponse> samples) {
    }

    public record InvoiceRefResponse(UUID id, String reference) {
    }

    public record FieldResponse(String path, String value, BigDecimal confidence, String confidenceLevel,
            String reviewState, String correctedValue) {
    }

    public record ExtractionResponse(UUID id, String filename, String mediaType, long sizeBytes, String provider,
            String model, boolean simulated, String status, String reviewStatus, String errorCode,
            String errorMessage, String requestedBy, String reviewedBy, Instant createdAt, Instant reviewedAt,
            boolean documentAvailable, InvoiceRefResponse invoice, List<FieldResponse> fields) {

        static ExtractionResponse from(ExtractionService.View v) {
            return new ExtractionResponse(v.id(), v.filename(), v.mediaType(), v.sizeBytes(), v.provider(), v.model(),
                    v.simulated(), v.status(), v.reviewStatus(), v.errorCode(), v.errorMessage(), v.requestedBy(),
                    v.reviewedBy(), v.createdAt(), v.reviewedAt(), v.documentAvailable(),
                    v.invoiceId() == null ? null : new InvoiceRefResponse(v.invoiceId(), v.invoiceReference()),
                    v.fields().stream().map(f -> new FieldResponse(f.path(), f.value(), f.confidence(),
                            f.confidenceLevel(), f.reviewState(), f.correctedValue())).toList());
        }
    }
}
