package com.finpilot.isolation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.isolation.IsolationEndpointCatalog;
import com.finpilot.support.isolation.IsolationEndpointCatalog.ApiEndpoint;
import com.finpilot.support.isolation.IsolationEndpointCatalog.Attack;
import com.finpilot.support.isolation.IsolationEndpointCatalog.Entry;
import com.finpilot.support.isolation.TwoWorkspaces;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Workspace isolation, table-driven from {@link IsolationEndpointCatalog} (docs/security-design.md §12.1).
 *
 * <p>For every catalogued attack, with a fresh victim A and attacker B:
 * <ol>
 *   <li>B's request gets exactly the expected status (404 for A's identifiers — indistinguishable from "missing");</li>
 *   <li>the response contains none of A's identifiers;</li>
 *   <li>a full digest of A's rows in every workspace-owned table is unchanged;</li>
 *   <li>A's session still works.</li>
 * </ol>
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkspaceIsolationIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private DemoApiClient api;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
    }

    @TestFactory
    Stream<DynamicTest> everyCataloguedAttackIsContained() {
        List<DynamicTest> tests = new ArrayList<>();
        for (Entry entry : IsolationEndpointCatalog.entries()) {
            for (Attack attack : entry.attacks()) {
                tests.add(dynamicTest(entry.endpoint() + " — " + attack.description(), () -> verify(attack)));
            }
        }
        return tests.stream();
    }

    private void verify(Attack attack) {
        TwoWorkspaces w = TwoWorkspaces.create(api, jdbc);
        Map<String, String> victimBefore = w.victimDigest();

        Response response = attack.call().apply(w);

        assertThat(response.status()).as("status").isEqualTo(attack.expectedStatus());
        assertThat(withoutEchoedRequestPath(response.body())).as("response must not leak A's identifiers")
                .doesNotContain(w.victimIds());
        assertThat(w.victimDigest()).as("A's data must be unchanged").isEqualTo(victimBefore);
        assertThat(api.send("GET", "/api/v1/demo/session", w.victim().token(), null, null).status())
                .as("A's session still works").isEqualTo(200);
    }

    /**
     * RFC 9457's {@code instance} member echoes the request path, which contains the id B itself sent — that tells B
     * nothing new. Everything else in the body must be free of A's identifiers.
     */
    private String withoutEchoedRequestPath(String body) {
        if (body == null || !body.startsWith("{")) {
            return body;
        }
        ObjectNode json = (ObjectNode) JSON.readTree(body);
        json.remove("instance");
        return json.toString();
    }

    @Test
    void catalogueCoversEveryApiEndpointAndHasNoStaleEntries() {
        List<ApiEndpoint> mapped = mappedApiEndpoints();
        List<Entry> catalog = IsolationEndpointCatalog.entries();

        assertThat(mapped).as("endpoints discovered from Spring MVC").isNotEmpty();
        assertThat(IsolationEndpointCatalog.uncatalogued(mapped, catalog))
                .as("endpoints without isolation tests — add them to IsolationEndpointCatalog").isEmpty();
        assertThat(IsolationEndpointCatalog.stale(mapped, catalog))
                .as("catalogue entries for endpoints that no longer exist").isEmpty();
    }

    @Test
    void completenessCheckReportsANewUncataloguedEndpoint() {
        List<ApiEndpoint> mapped = new ArrayList<>(mappedApiEndpoints());
        ApiEndpoint newEndpoint = new ApiEndpoint("GET", "/api/v1/not-yet-built/{id}"); // a hypothetical endpoint
        mapped.add(newEndpoint);

        Set<ApiEndpoint> missing = IsolationEndpointCatalog.uncatalogued(mapped, IsolationEndpointCatalog.entries());

        assertThat(missing).containsExactly(newEndpoint);
    }

    @Test
    void attackerListsOnlyItsOwnIdentities() {
        TwoWorkspaces w = TwoWorkspaces.create(api, jdbc);

        Response attackerView = api.send("GET", "/api/v1/demo/session", w.attacker().token(), null, null);

        assertThat(attackerView.jsonBody().get("availableActors").findValuesAsString("id"))
                .hasSize(3)
                .doesNotContainAnyElementsOf(w.victimIds());
    }

    @Test
    void attackerActivityIsAuditedOnlyInItsOwnWorkspace() {
        TwoWorkspaces w = TwoWorkspaces.create(api, jdbc);
        int victimEvents = auditCount(w.victimWorkspace());

        api.send("PUT", "/api/v1/demo/session/actor", w.attacker().token(), w.attacker().csrfToken(),
                "{\"actorId\":\"" + w.attacker().actorIdWithTitle("Approver") + "\"}");

        assertThat(auditCount(w.victimWorkspace())).isEqualTo(victimEvents);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ?"
                + " AND action = 'ACTOR_SWITCHED'", Integer.class, w.attackerWorkspace())).isEqualTo(1);
    }

    private int auditCount(UUID workspace) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE workspace_id = ?", Integer.class,
                workspace);
    }

    /** Every (method, path) under /api/v1 that Spring MVC actually serves. */
    private List<ApiEndpoint> mappedApiEndpoints() {
        List<ApiEndpoint> endpoints = new ArrayList<>();
        for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
            for (String path : info.getPatternValues()) {
                if (!path.startsWith("/api/v1/")) {
                    continue;
                }
                var methods = info.getMethodsCondition().getMethods();
                if (methods.isEmpty()) {
                    // A mapping without an HTTP method accepts every method; it can never be catalogued silently.
                    endpoints.add(new ApiEndpoint("ANY", path));
                }
                methods.forEach(method -> endpoints.add(new ApiEndpoint(method.name(), path)));
            }
        }
        return endpoints;
    }
}
