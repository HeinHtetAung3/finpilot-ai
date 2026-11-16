package com.finpilot.demo.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.common.ratelimit.FixedWindowRateLimiter;
import com.finpilot.common.web.ApiException;
import com.finpilot.config.DemoProperties;
import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.domain.DemoWorkspaceStatus;
import com.finpilot.demo.domain.SessionRevokeReason;
import com.finpilot.demo.persistence.DemoActorEntity;
import com.finpilot.demo.persistence.DemoActorRepository;
import com.finpilot.demo.persistence.DemoSessionEntity;
import com.finpilot.demo.persistence.DemoSessionRepository;
import com.finpilot.demo.persistence.DemoWorkspaceEntity;
import com.finpilot.demo.persistence.DemoWorkspaceRepository;
import com.finpilot.demo.seed.SeededIdentities;
import com.finpilot.demo.seed.WorkspaceSeedService;
import com.finpilot.security.CsrfTokenService;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.SessionTokenService;
import com.finpilot.security.SessionTokenService.IssuedToken;

/**
 * Demo session lifecycle: start, read, switch identity, end (docs/security-design.md §3 and §6).
 *
 * <p>The workspace and identity always come from the authenticated {@link DemoPrincipal}; nothing a client sends
 * can select another workspace. Every multi-row change runs in one transaction.
 */
@Service
public class DemoSessionService {

    private static final Logger log = LoggerFactory.getLogger(DemoSessionService.class);

    private final DemoWorkspaceRepository workspaces;
    private final DemoActorRepository actors;
    private final DemoSessionRepository sessions;
    private final SessionTokenService tokens;
    private final CsrfTokenService csrfTokens;
    private final DemoProperties properties;
    private final Clock clock;
    private final FixedWindowRateLimiter startLimiter;
    private final FixedWindowRateLimiter resetLimiter;
    private final AuditService audit;
    private final WorkspaceSeedService seeder;

    public DemoSessionService(DemoWorkspaceRepository workspaces, DemoActorRepository actors,
            DemoSessionRepository sessions, SessionTokenService tokens, CsrfTokenService csrfTokens,
            DemoProperties properties, Clock clock, AuditService audit, WorkspaceSeedService seeder) {
        this.workspaces = workspaces;
        this.actors = actors;
        this.sessions = sessions;
        this.tokens = tokens;
        this.csrfTokens = csrfTokens;
        this.properties = properties;
        this.clock = clock;
        this.audit = audit;
        this.seeder = seeder;
        this.startLimiter = new FixedWindowRateLimiter(properties.sessionCreationLimitPerHour(),
                Duration.ofHours(1), clock);
        this.resetLimiter = new FixedWindowRateLimiter(properties.resetLimitPerHour(), Duration.ofHours(1), clock);
    }

    /**
     * Starts a new demo: workspace + three identities + session, in one transaction. A caller that already holds a
     * valid session has it replaced (old session revoked, old workspace expired).
     *
     * @param clientKey   rate-limit key (client IP)
     * @param previous    the caller's current session, or {@code null}
     */
    @Transactional
    public StartedSession start(String clientKey, DemoPrincipal previous) {
        startLimiter.tryAcquire(clientKey).ifPresent(retryAfter -> {
            throw ApiException.rateLimited(retryAfter);
        });

        Instant now = clock.instant();
        long active = workspaces.countByStatusAndExpiresAtAfter(DemoWorkspaceStatus.ACTIVE, now);
        if (active >= properties.maxActiveWorkspaces()) {
            log.warn("Demo capacity reached: {} active workspaces", active);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEMO_CAPACITY_REACHED",
                    "The demo is busy right now. Please try again in a few minutes.");
        }

        if (previous != null) {
            endSession(previous, SessionRevokeReason.REPLACED, now);
        }

        Instant expiresAt = now.plus(properties.sessionAbsoluteLifetime());
        DemoWorkspaceEntity workspace = workspaces.save(new DemoWorkspaceEntity(
                UUID.randomUUID(), WorkspaceSeedService.SEED_VERSION, DemoWorkspaceStatus.ACTIVE, now, expiresAt));

        // All synthetic data comes from the seed framework, in this same transaction.
        SeededIdentities identities = seeder.seed(workspace.getId(), now).require(SeededIdentities.class);
        List<DemoActorEntity> seeded = identities.all();
        DemoActorEntity clerk = identities.get(ActorKey.CLERK);

        IssuedToken token = tokens.issue();
        DemoSessionEntity session = sessions.save(
                DemoSessionEntity.start(workspace.getId(), clerk.getId(), token.hash(), now, expiresAt));

        audit.record(AuditActor.actor(workspace.getId(), clerk.getId(), clerk.getRoles()),
                AuditEvent.of("SESSION_STARTED", "DEMO_SESSION")
                        .summary("Demo workspace created with synthetic data; acting as " + clerk.getDisplayName())
                        .build());
        log.info("demo.session.started workspaceExpiresAt={}", expiresAt);
        return new StartedSession(token.token(), session.getAbsoluteExpiresAt(),
                snapshot(workspace, clerk, seeded, session, token.hash()));
    }

    @Transactional(readOnly = true)
    public SessionSnapshot current(DemoPrincipal principal) {
        DemoSessionEntity session = sessions.findByWorkspaceIdAndId(principal.workspaceId(), principal.sessionId())
                .orElseThrow(() -> ApiException.notFound("Session"));
        DemoWorkspaceEntity workspace = workspace(principal);
        List<DemoActorEntity> all = actors.findByWorkspaceId(principal.workspaceId());
        DemoActorEntity active = actorIn(principal.workspaceId(), principal.actorId());
        return snapshot(workspace, active, all, session, principal.tokenHash());
    }

    /**
     * Switches identity. The actor is looked up <b>inside the caller's workspace</b>, so an actor id from another
     * workspace is simply "not found". The session token is rotated (privilege change), which also rotates the
     * CSRF token; the old cookie stops working immediately.
     */
    @Transactional
    public StartedSession switchActor(DemoPrincipal principal, UUID actorId) {
        DemoActorEntity target = actorIn(principal.workspaceId(), actorId);
        DemoActorEntity previous = actorIn(principal.workspaceId(), principal.actorId());
        DemoSessionEntity session = lockedSession(principal);

        IssuedToken token = tokens.issue();
        session.switchActor(target.getId(), token.hash(), clock.instant());
        audit.record(AuditActor.of(principal),
                AuditEvent.of("ACTOR_SWITCHED", "DEMO_SESSION")
                        .summary(previous.getDisplayName() + " switched to " + target.getDisplayName()
                                + " (" + target.getTitle() + ")")
                        .change("identity", previous.getDisplayName(), target.getDisplayName())
                        .build());
        log.info("demo.session.actor_switched to={}", target.getActorKey());

        List<DemoActorEntity> all = actors.findByWorkspaceId(principal.workspaceId());
        return new StartedSession(token.token(), session.getAbsoluteExpiresAt(),
                snapshot(workspace(principal), target, all, session, token.hash()));
    }

    /**
     * Workspace reset by <b>atomic replacement</b> (docs/security-design.md §9): a freshly seeded workspace is created,
     * the caller's session moves to it as the same identity slot with a rotated token, and the old workspace is
     * expired for the cleanup job. Everything happens in one transaction: if any step fails, the visitor keeps the old
     * workspace and session unchanged. Other visitors' workspaces are never touched — the old workspace comes from the
     * principal, not from the request.
     */
    @Transactional
    public StartedSession resetWorkspace(DemoPrincipal principal) {
        resetLimiter.tryAcquire(principal.sessionId().toString()).ifPresent(retryAfter -> {
            throw ApiException.rateLimited(retryAfter);
        });
        Instant now = clock.instant();
        DemoSessionEntity session = lockedSession(principal);
        DemoWorkspaceEntity previous = workspace(principal);
        DemoActorEntity currentIdentity = actorIn(principal.workspaceId(), principal.actorId());
        long previousEvents = audit.countEvents(previous.getId());

        // The new workspace lives exactly as long as the session; a reset never extends the demo.
        DemoWorkspaceEntity fresh = workspaces.save(new DemoWorkspaceEntity(UUID.randomUUID(),
                WorkspaceSeedService.SEED_VERSION, DemoWorkspaceStatus.ACTIVE, now, session.getAbsoluteExpiresAt()));
        SeededIdentities identities = seeder.seed(fresh.getId(), now).require(SeededIdentities.class);
        DemoActorEntity sameIdentity = identities.get(currentIdentity.getActorKey());

        IssuedToken token = tokens.issue();
        session.moveToWorkspace(fresh.getId(), sameIdentity.getId(), token.hash(), now);
        previous.expire(now);

        audit.record(AuditActor.actor(fresh.getId(), sameIdentity.getId(), sameIdentity.getRoles()),
                AuditEvent.of("WORKSPACE_RESET", "DEMO_WORKSPACE")
                        .entity(previous.getId(), "previous workspace")
                        .summary(sameIdentity.getDisplayName() + " reset the workspace to fresh demo data"
                                + " (previous workspace had " + previousEvents
                                + (previousEvents == 1 ? " audit event)" : " audit events)"))
                        .change("auditEvents", previousEvents, 0)
                        .build());
        log.info("demo.workspace.reset previousAuditEvents={} seedVersion={}", previousEvents,
                WorkspaceSeedService.SEED_VERSION);
        return new StartedSession(token.token(), session.getAbsoluteExpiresAt(),
                snapshot(fresh, sameIdentity, identities.all(), session, token.hash()));
    }

    /** "End demo": revoke the session and expire its workspace for cleanup. */
    @Transactional
    public void end(DemoPrincipal principal) {
        endSession(principal, SessionRevokeReason.ENDED_BY_USER, clock.instant());
    }

    private void endSession(DemoPrincipal principal, SessionRevokeReason reason, Instant now) {
        lockedSession(principal).revoke(reason, now);
        workspace(principal).expire(now);
        audit.record(AuditActor.of(principal),
                AuditEvent.of("SESSION_ENDED", "DEMO_SESSION")
                        .summary("Demo session ended (" + reason.name().toLowerCase().replace('_', ' ') + ")")
                        .build());
        log.info("demo.session.ended reason={}", reason);
    }

    private DemoSessionEntity lockedSession(DemoPrincipal principal) {
        return sessions.findWithLockByWorkspaceIdAndId(principal.workspaceId(), principal.sessionId())
                .orElseThrow(() -> ApiException.notFound("Session"));
    }

    private DemoWorkspaceEntity workspace(DemoPrincipal principal) {
        return workspaces.findById(principal.workspaceId())
                .orElseThrow(() -> ApiException.notFound("Workspace"));
    }

    private DemoActorEntity actorIn(UUID workspaceId, UUID actorId) {
        return actors.findByWorkspaceIdAndId(workspaceId, actorId)
                .orElseThrow(() -> ApiException.notFound("Identity"));
    }

    private SessionSnapshot snapshot(DemoWorkspaceEntity workspace, DemoActorEntity active,
            List<DemoActorEntity> all, DemoSessionEntity session, byte[] tokenHash) {
        List<SessionSnapshot.ActorView> views = all.stream()
                .sorted(Comparator.comparing(DemoActorEntity::getActorKey))
                .map(DemoSessionService::view)
                .toList();
        return new SessionSnapshot(view(active), views, workspace.getSeedVersion(), workspace.getCreatedAt(),
                workspace.getExpiresAt(), session.getAbsoluteExpiresAt(), csrfTokens.tokenFor(tokenHash));
    }

    private static SessionSnapshot.ActorView view(DemoActorEntity actor) {
        return new SessionSnapshot.ActorView(actor.getId(), actor.getDisplayName(), actor.getTitle(),
                actor.getRoles().stream().sorted().toList());
    }

    /** Result of starting or rotating a session: the raw token goes only into Set-Cookie. */
    public record StartedSession(String token, Instant expiresAt, SessionSnapshot snapshot) {

        @Override
        public String toString() {
            return "StartedSession[token=****, expiresAt=" + expiresAt + "]";
        }
    }
}
