package com.finpilot.demo.application;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.finpilot.config.DemoProperties;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.SessionPrincipalResolver;
import com.finpilot.security.SessionTokenService;

/**
 * Resolves the session cookie into a {@link DemoPrincipal} on every request.
 *
 * <p>This is the hot path, so it is one explicit SQL query (session + workspace state + roles) instead of
 * several ORM loads. All validity rules live in the WHERE clause: not revoked, not past the absolute lifetime,
 * not idle too long, workspace still ACTIVE and unexpired.
 *
 * <p>{@code last_seen_at} (sliding idle timeout) is written at most once per minute per session, so ordinary
 * reads don't turn into a database write each.
 */
@Component
public class DemoSessionAuthenticator implements SessionPrincipalResolver {

    private static final Duration LAST_SEEN_WRITE_INTERVAL = Duration.ofMinutes(1);

    private static final String FIND_VALID_SESSION = """
            SELECT s.id, s.workspace_id, s.active_actor_id, s.last_seen_at,
                   (SELECT array_agg(r.role)
                      FROM demo_actor_roles r
                     WHERE r.actor_id = s.active_actor_id AND r.workspace_id = s.workspace_id) AS roles
              FROM demo_sessions s
              JOIN demo_workspaces w ON w.id = s.workspace_id
             WHERE s.token_hash = :tokenHash
               AND s.revoked_at IS NULL
               AND s.absolute_expires_at > :now
               AND s.last_seen_at > :idleCutoff
               AND w.status = 'ACTIVE'
               AND w.expires_at > :now
            """;

    private final JdbcClient jdbc;
    private final SessionTokenService tokens;
    private final DemoProperties properties;
    private final Clock clock;

    public DemoSessionAuthenticator(JdbcClient jdbc, SessionTokenService tokens, DemoProperties properties,
            Clock clock) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Optional<DemoPrincipal> resolve(String rawToken) {
        if (!tokens.isWellFormed(rawToken)) {
            return Optional.empty();
        }
        byte[] tokenHash = tokens.hash(rawToken);
        Instant now = clock.instant();

        Optional<ValidSession> session = jdbc.sql(FIND_VALID_SESSION)
                .param("tokenHash", tokenHash)
                .param("now", Timestamp.from(now))
                .param("idleCutoff", Timestamp.from(now.minus(properties.sessionIdleTimeout())))
                .query((rs, rowNum) -> new ValidSession(
                        rs.getObject("id", UUID.class),
                        rs.getObject("workspace_id", UUID.class),
                        rs.getObject("active_actor_id", UUID.class),
                        rs.getTimestamp("last_seen_at").toInstant(),
                        toRoles(rs.getArray("roles"))))
                .optional();

        session.ifPresent(s -> touch(s, now));
        return session.map(s -> new DemoPrincipal(s.id(), s.workspaceId(), s.actorId(), s.roles(), tokenHash));
    }

    private void touch(ValidSession session, Instant now) {
        if (session.lastSeenAt().isBefore(now.minus(LAST_SEEN_WRITE_INTERVAL))) {
            jdbc.sql("UPDATE demo_sessions SET last_seen_at = :now WHERE id = :id AND last_seen_at < :now")
                    .param("now", Timestamp.from(now))
                    .param("id", session.id())
                    .update();
        }
    }

    private static Set<DemoRole> toRoles(Array sqlArray) throws SQLException {
        Set<DemoRole> roles = EnumSet.noneOf(DemoRole.class);
        if (sqlArray != null) {
            for (Object role : (Object[]) sqlArray.getArray()) {
                roles.add(DemoRole.valueOf(role.toString()));
            }
        }
        return roles;
    }

    private record ValidSession(UUID id, UUID workspaceId, UUID actorId, Instant lastSeenAt, Set<DemoRole> roles) {
    }
}
