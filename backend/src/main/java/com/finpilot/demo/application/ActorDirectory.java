package com.finpilot.demo.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Display names of demo identities for other modules ("checked by Jordan Lee, AP Clerk"); workspace-scoped. */
@Service
@Transactional(readOnly = true)
public class ActorDirectory {

    private final JdbcClient jdbc;

    public ActorDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Names by actor id; ids of other workspaces are silently absent. */
    public Map<UUID, ActorName> names(UUID workspaceId, Collection<UUID> actorIds) {
        if (actorIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                SELECT id, display_name, title FROM demo_actors
                 WHERE workspace_id = :workspaceId AND id IN (:ids)
                """)
                .param("workspaceId", workspaceId)
                .param("ids", actorIds)
                .query((rs, n) -> new ActorName(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getString("title")))
                .list().stream()
                .collect(Collectors.toMap(ActorName::id, a -> a));
    }

    /** Whether the actor exists in this workspace and holds the role (another workspace's actor = false). */
    public boolean hasRole(UUID workspaceId, UUID actorId, String role) {
        return jdbc.sql("""
                SELECT count(*) FROM demo_actor_roles
                 WHERE workspace_id = :workspaceId AND actor_id = :actorId AND role = :role
                """)
                .param("workspaceId", workspaceId)
                .param("actorId", actorId)
                .param("role", role)
                .query(Long.class).single() > 0;
    }

    public record ActorName(UUID id, String displayName, String title) {
    }
}
