package com.finpilot.demo.seed;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.persistence.DemoActorEntity;
import com.finpilot.demo.persistence.DemoActorRepository;

/**
 * Seeds the workspace's demo identities (AP Clerk, Approver, Finance Manager) from the {@link ActorKey} catalogue.
 * Runs first: every later seeder may attribute records to these identities.
 */
@Component
public class IdentitySeeder implements WorkspaceSeeder {

    private final DemoActorRepository actors;

    public IdentitySeeder(DemoActorRepository actors) {
        this.actors = actors;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String name() {
        return "identities";
    }

    @Override
    public void seed(SeedContext context) {
        Map<ActorKey, DemoActorEntity> seeded = new EnumMap<>(ActorKey.class);
        for (ActorKey key : ActorKey.values()) {
            seeded.put(key, actors.save(DemoActorEntity.seeded(context.workspaceId(), key, context.createdAt())));
        }
        context.publish(SeededIdentities.class, new SeededIdentities(seeded));
    }
}
