package com.finpilot.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/** {@code GET /audit-events} against real PostgreSQL: order, content, filters, paging, and what is never exposed. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class AuditEventsIT {

    private static final String EVENTS = "/api/v1/audit-events";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
    }

    @Test
    void eventsAreNewestFirstWithActorEntitySummaryAndChanges() {
        String supplier = createSupplier("AUD-01");
        api.send("POST", "/api/v1/suppliers/" + supplier + "/deactivate", session.token(), session.csrfToken(), null);

        JsonNode items = get("").jsonBody().get("items");

        assertThat(items.findValuesAsString("action")).containsExactly("SUPPLIER_DEACTIVATED", "SUPPLIER_CREATED",
                "SESSION_STARTED", "WORKSPACE_SEEDED");
        JsonNode event = items.get(0);
        assertThat(event.get("entityType").asString()).isEqualTo("SUPPLIER");
        assertThat(event.get("entityId").asString()).isEqualTo(supplier);
        assertThat(event.get("entityLabel").asString()).isEqualTo("AUD-01");
        assertThat(event.get("actor").get("displayName").asString()).isEqualTo("Jordan Lee");
        assertThat(event.get("actor").get("roles").get(0).asString()).isEqualTo("AP_CLERK");
        assertThat(event.get("changes").get("status").get("from").asString()).isEqualTo("ACTIVE");
        assertThat(event.get("changes").get("status").get("to").asString()).isEqualTo("INACTIVE");
        assertThat(event.get("summary").asString()).contains("AUD-01");

        JsonNode seeded = items.get(3);
        assertThat(seeded.get("actor").get("id").isNull()).isTrue();
        assertThat(seeded.get("actor").get("displayName").asString()).isEqualTo("SYSTEM");
        assertThat(seeded.get("actor").get("roles")).isEmpty();
    }

    @Test
    void filtersCombine() {
        String supplier = createSupplier("AUD-02");
        as("Finance Manager");
        createSupplier("AUD-03");

        assertThat(actions("?entityType=SUPPLIER")).containsExactly("SUPPLIER_CREATED", "SUPPLIER_CREATED");
        assertThat(actions("?entityType=SUPPLIER&entityId=" + supplier)).containsExactly("SUPPLIER_CREATED");
        assertThat(actions("?action=ACTOR_SWITCHED")).containsExactly("ACTOR_SWITCHED");
        assertThat(actions("?actorId=" + actor("Finance Manager"))).containsExactly("SUPPLIER_CREATED");
        assertThat(actions("?actorId=" + actor("Finance Manager") + "&action=ACTOR_SWITCHED")).isEmpty();
        assertThat(actions("?action=NOTHING_LIKE_THIS")).isEmpty();
    }

    @Test
    void theTimeRangeIncludesItsStartAndExcludesItsEnd() {
        createSupplier("AUD-04");
        Instant at = jdbc.queryForObject("SELECT occurred_at FROM audit_logs WHERE workspace_id = ?"
                + " AND action = 'SUPPLIER_CREATED'", java.sql.Timestamp.class, workspace).toInstant();

        assertThat(actions("?from=" + at)).containsExactly("SUPPLIER_CREATED");
        assertThat(actions("?action=SUPPLIER_CREATED&to=" + at)).isEmpty();
        assertThat(actions("?action=SUPPLIER_CREATED&from=" + at + "&to=" + at.plusMillis(1)))
                .containsExactly("SUPPLIER_CREATED");
        assertThat(actions("?from=" + at.plusSeconds(60))).isEmpty();
    }

    @Test
    void pagesAreStableAndLimited() {
        for (int i = 0; i < 5; i++) {
            createSupplier("AUD-1" + i);
        }
        JsonNode first = get("?action=SUPPLIER_CREATED&size=2").jsonBody();
        JsonNode last = get("?action=SUPPLIER_CREATED&size=2&page=2").jsonBody();

        assertThat(first.get("items").findValuesAsString("entityLabel")).containsExactly("AUD-14", "AUD-13");
        assertThat(last.get("items").findValuesAsString("entityLabel")).containsExactly("AUD-10");
        assertThat(first.get("page").get("totalElements").asInt()).isEqualTo(5);
        assertThat(first.get("page").get("totalPages").asInt()).isEqualTo(3);
        assertThat(get("?size=101").status()).isEqualTo(400);
    }

    @Test
    void invalidFiltersAreRefused() {
        assertThat(code(get("?entityType=invoice"))).isEqualTo("INVALID_FILTER");
        assertThat(code(get("?action=INVOICE%27%20OR%201=1"))).isEqualTo("INVALID_FILTER");
        assertThat(code(get("?from=2026-02-01T00:00:00Z&to=2026-01-01T00:00:00Z"))).isEqualTo("INVALID_FILTER");
        assertThat(get("?from=yesterday").status()).isEqualTo(400);
        assertThat(get("?actorId=jordan").status()).isEqualTo(400);
    }

    @Test
    void everyIdentityReadsTheSameHistoryAndNobodyCanChangeIt() {
        String id = get("").jsonBody().get("items").get(0).get("id").asString();
        as("Approver");
        assertThat(get("").status()).isEqualTo(200);

        for (String method : new String[] {"POST", "PUT", "DELETE"}) {
            assertThat(api.send(method, EVENTS, session.token(), session.csrfToken(), "{}").status())
                    .as(method).isEqualTo(405);
            assertThat(api.send(method, EVENTS + "/" + id, session.token(), session.csrfToken(), "{}").status())
                    .as(method + " by id").isEqualTo(404);
        }
        assertThat(api.send("GET", EVENTS, null, null, null).status()).as("no session").isEqualTo(401);
    }

    @Test
    void workspaceIdsAndSecretsAreNeverExposedEvenAfterAReset() {
        String previousToken = session.token();
        UUID previous = workspace;
        session = DemoSession.from(api.send("POST", "/api/v1/demo/workspace/reset", session.token(),
                session.csrfToken(), "{\"confirmation\":\"RESET\"}"));
        workspace = TestSessions.workspaceOf(jdbc, session.token());

        Response response = get("");

        JsonNode reset = response.jsonBody().get("items").get(0);
        assertThat(reset.get("action").asString()).isEqualTo("WORKSPACE_RESET");
        assertThat(reset.get("entityId").isNull()).isTrue();
        assertThat(response.body()).doesNotContain(previous.toString(), workspace.toString(), previousToken,
                session.token(), session.csrfToken());
    }

    // --- helpers ---

    private String createSupplier(String code) {
        Response created = api.send("POST", "/api/v1/suppliers", session.token(), session.csrfToken(), """
                {"supplierCode":"%s","name":"Audit Test Supplies","defaultCurrency":"USD","paymentTermsDays":30}"""
                .formatted(code));
        assertThat(created.status()).isEqualTo(201);
        return created.jsonBody().get("id").asString();
    }

    private void as(String title) {
        session = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", session.token(),
                session.csrfToken(), "{\"actorId\":\"" + actor(title) + "\"}"));
    }

    private String actor(String title) {
        return session.actorIdWithTitle(title);
    }

    private Response get(String query) {
        return api.send("GET", EVENTS + query, session.token(), null, null);
    }

    private java.util.List<String> actions(String query) {
        Response response = get(query);
        assertThat(response.status()).isEqualTo(200);
        return response.jsonBody().get("items").findValuesAsString("action");
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }
}
