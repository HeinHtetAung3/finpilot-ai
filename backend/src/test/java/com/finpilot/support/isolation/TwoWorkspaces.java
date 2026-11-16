package com.finpilot.support.isolation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Two independent demo visitors: <b>A</b> (the victim, whose data must never change) and <b>B</b> (the attacker,
 * who knows A's identifiers). Created through the real API, exactly as browsers would.
 */
public final class TwoWorkspaces {

    private final DemoApiClient api;
    private final JdbcTemplate jdbc;
    private final DemoSession a;
    private final DemoSession b;
    private final UUID workspaceA;
    private final UUID workspaceB;

    private TwoWorkspaces(DemoApiClient api, JdbcTemplate jdbc) {
        this.api = api;
        this.jdbc = jdbc;
        this.a = api.startDemo();
        this.b = api.startDemo();
        this.workspaceA = TestSessions.workspaceOf(jdbc, a.token());
        this.workspaceB = TestSessions.workspaceOf(jdbc, b.token());
    }

    public static TwoWorkspaces create(DemoApiClient api, JdbcTemplate jdbc) {
        return new TwoWorkspaces(api, jdbc);
    }

    public DemoApiClient api() {
        return api;
    }

    public DemoSession victim() {
        return a;
    }

    public DemoSession attacker() {
        return b;
    }

    public UUID victimWorkspace() {
        return workspaceA;
    }

    public UUID attackerWorkspace() {
        return workspaceB;
    }

    /** Every identifier of A that B could have learned (from a shared link, a screenshot, a guess...). */
    public List<String> victimIds() {
        List<String> ids = new ArrayList<>();
        for (JsonNode actor : a.body().get("availableActors")) {
            ids.add(actor.get("id").asString());
        }
        ids.add(workspaceA.toString());
        return ids;
    }

    public Map<String, String> victimDigest() {
        return WorkspaceStateDigest.of(jdbc, workspaceA);
    }
}
