package com.finpilot.audit.api;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditTrail;
import com.finpilot.common.web.ApiException;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.security.DemoPrincipal;

/**
 * The workspace's audit history (docs/api-design.md §3.10, BR-10): read-only, newest first, for every identity. There
 * is no endpoint that writes, changes or deletes audit events.
 */
@RestController
@RequestMapping("/api/v1/audit-events")
public class AuditController {

    /** Same shape as the database CHECKs on action and entity_type. */
    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z_]{1,59}");

    private final AuditTrail audit;

    public AuditController(AuditTrail audit) {
        this.audit = audit;
    }

    /** {@code from} is inclusive and {@code to} exclusive (ISO-8601 instants). */
    @GetMapping
    public PageResponse<AuditEventResponse> list(@AuthenticationPrincipal DemoPrincipal principal,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER", "from must be before to.");
        }
        Pageable pageable = PageRequests.of(page, size, null, Map.of(), Sort.unsorted(), "id");
        return PageResponse.from(audit.search(principal.workspaceId(),
                new AuditTrail.Filter(name("entityType", entityType), entityId, name("action", action), actorId,
                        from, to),
                pageable), AuditEventResponse::from);
    }

    private static String name(String parameter, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!NAME.matcher(value).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER",
                    parameter + " must be an upper-case name such as INVOICE.");
        }
        return value;
    }

    /** Snapshot of the actor at the time of the event; {@code id} is null for SYSTEM (seed data, cleanup). */
    public record AuditActorResponse(UUID id, String displayName, List<String> roles) {
    }

    /**
     * {@code entityId} is only given for business records. Session and workspace events keep their technical ids on
     * the server: workspace ids are never part of an API response.
     */
    public record AuditEventResponse(UUID id, Instant occurredAt, AuditActorResponse actor, String action,
            String entityType, UUID entityId, String entityLabel, String summary,
            Map<String, AuditEvent.Change> changes) {

        static AuditEventResponse from(AuditTrail.Event e) {
            AuditTrail.Entry entry = e.entry();
            List<String> roles = e.actorId() == null ? List.of() : Arrays.asList(entry.actorRoles().split(","));
            return new AuditEventResponse(e.id(), entry.occurredAt(),
                    new AuditActorResponse(e.actorId(), entry.actorDisplayName(), roles), entry.action(),
                    e.entityType(), e.entityType().startsWith("DEMO_") ? null : e.entityId(), e.entityLabel(),
                    entry.summary(), entry.changes());
        }
    }
}
