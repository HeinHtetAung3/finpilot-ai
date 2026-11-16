package com.finpilot.demo.seed;

import java.util.List;
import java.util.Map;

import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.persistence.DemoActorEntity;

/** Output of {@link IdentitySeeder}: the workspace's identities by slot. */
public record SeededIdentities(Map<ActorKey, DemoActorEntity> byKey) {

    public SeededIdentities {
        byKey = Map.copyOf(byKey);
    }

    public DemoActorEntity get(ActorKey key) {
        DemoActorEntity actor = byKey.get(key);
        if (actor == null) {
            throw new IllegalStateException("Identity " + key + " was not seeded");
        }
        return actor;
    }

    public List<DemoActorEntity> all() {
        return byKey.values().stream().toList();
    }
}
