package com.finpilot.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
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

/**
 * Supplier management (Phase 4, BR-03) over real HTTP and PostgreSQL: CRUD, roles, per-workspace uniqueness,
 * optimistic locking, audit, validation, list filtering/sorting/paging and the seeded suppliers.
 * Cross-workspace attacks live in the isolation catalogue.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class SupplierIT {

    private static final String SUPPLIERS = "/api/v1/suppliers";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;
    private DemoSession clerk;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        clerk = api.startDemo();
    }

    // --- seed & reads ---

    @Test
    void newWorkspaceHasTheFourSeededSuppliersSortedByName() {
        JsonNode page = api.send("GET", SUPPLIERS, clerk.token(), null, null).jsonBody();

        assertThat(page.get("items").findValuesAsString("supplierCode"))
                .containsExactly("BLUEPEAK-03", "COPPER-02", "HARBOR-01", "ORBIT-04");
        assertThat(page.get("page").get("totalElements").asInt()).isEqualTo(4);
        assertThat(page.get("items").findValuesAsString("status"))
                .containsExactly("ACTIVE", "ACTIVE", "ACTIVE", "INACTIVE");
    }

    @Test
    void listFiltersSearchesSortsAndPages() {
        assertThat(codes("?status=INACTIVE")).containsExactly("ORBIT-04");
        assertThat(codes("?q=logist")).containsExactly("COPPER-02");
        assertThat(codes("?q=harbor-0")).containsExactly("HARBOR-01");
        assertThat(codes("?q=%25")).as("a typed %% is a literal, not a wildcard").isEmpty();
        assertThat(codes("?currency=USD")).containsExactly("BLUEPEAK-03", "ORBIT-04");
        assertThat(codes("?currency=USD&status=ACTIVE")).containsExactly("BLUEPEAK-03");
        assertThat(codes("?currency=EUR&q=copper")).containsExactly("COPPER-02");
        assertThat(codes("?currency=GBP&q=copper")).isEmpty();
        assertThat(codes("?sort=supplierCode,desc")).containsExactly("ORBIT-04", "HARBOR-01", "COPPER-02",
                "BLUEPEAK-03");

        JsonNode secondPage = api.send("GET", SUPPLIERS + "?size=3&page=1", clerk.token(), null, null).jsonBody();
        assertThat(secondPage.get("items").findValuesAsString("supplierCode")).containsExactly("ORBIT-04");
        assertThat(secondPage.get("page").get("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void invalidListParametersAreRejected() {
        assertThat(code(api.send("GET", SUPPLIERS + "?sort=contactEmail", clerk.token(), null, null)))
                .isEqualTo("INVALID_SORT");
        assertThat(code(api.send("GET", SUPPLIERS + "?size=101", clerk.token(), null, null)))
                .isEqualTo("INVALID_PAGE");
        assertThat(code(api.send("GET", SUPPLIERS + "?status=DELETED", clerk.token(), null, null)))
                .isEqualTo("INVALID_FILTER");
        assertThat(code(api.send("GET", SUPPLIERS + "?currency=JPY", clerk.token(), null, null)))
                .isEqualTo("INVALID_FILTER");
        assertThat(code(api.send("GET", SUPPLIERS + "?currency=usd", clerk.token(), null, null)))
                .isEqualTo("INVALID_FILTER");
    }

    // --- create ---

    @Test
    void clerkCreatesASupplierWhichIsAuditedOnce() {
        Response created = create(clerk, "ACME-77", "  Acme Fictional Components  ", "ap@acme.example.com");

        assertThat(created.status()).isEqualTo(201);
        JsonNode body = created.jsonBody();
        assertThat(body.get("name").asString()).as("trimmed").isEqualTo("Acme Fictional Components");
        assertThat(body.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(body.get("version").asLong()).isZero();
        String id = body.get("id").asString();
        assertThat(api.send("GET", SUPPLIERS + "/" + id, clerk.token(), null, null).status()).isEqualTo(200);

        List<Map<String, Object>> audit = supplierAudit(id);
        assertThat(audit).singleElement().satisfies(event -> {
            assertThat(event).containsEntry("action", "SUPPLIER_CREATED")
                    .containsEntry("actor_display_name", "Jordan Lee")
                    .containsEntry("entity_label", "ACME-77");
        });
    }

    @Test
    void supplierCodesAreUniquePerWorkspaceButReusableAcrossWorkspaces() {
        assertThat(create(clerk, "SHARED-01", "First", null).status()).isEqualTo(201);

        Response duplicate = create(clerk, "SHARED-01", "Second", null);
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(code(duplicate)).isEqualTo("DUPLICATE_SUPPLIER_CODE");
        assertThat(code(create(clerk, "HARBOR-01", "Clash with seed", null))).isEqualTo("DUPLICATE_SUPPLIER_CODE");

        DemoSession otherVisitor = api.startDemo();
        assertThat(create(otherVisitor, "SHARED-01", "Same code elsewhere", null).status()).isEqualTo(201);
    }

    @Test
    void createValidatesEveryFieldWithFieldErrors() {
        Response invalid = api.send("POST", SUPPLIERS, clerk.token(), clerk.csrfToken(), """
                {"supplierCode":"bad code","name":"X","contactEmail":"jane.doe@gmail.com",
                 "defaultCurrency":"JPY","paymentTermsDays":365}""");

        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.jsonBody().get("errors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("supplierCode", "name", "contactEmail", "defaultCurrency",
                        "paymentTermsDays");
        assertThat(invalid.body()).as("rejected values are never echoed").doesNotContain("gmail");
    }

    // --- update ---

    @Test
    void updateRequiresTheCurrentVersionAndAuditsOnlyChangedFields() {
        JsonNode supplier = create(clerk, "EDIT-01", "Editable Ltd", "old@edit.example.com").jsonBody();
        String id = supplier.get("id").asString();

        Response updated = update(clerk, id, "Editable Ltd", "new@edit.example.com", 60, 0);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.jsonBody().get("version").asLong()).isEqualTo(1);
        assertThat(updated.jsonBody().get("paymentTermsDays").asInt()).isEqualTo(60);

        Response stale = update(clerk, id, "Someone else's edit", null, 10, 0);
        assertThat(stale.status()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("VERSION_CONFLICT");

        Map<String, Object> event = supplierAudit(id).stream()
                .filter(e -> e.get("action").equals("SUPPLIER_UPDATED")).findFirst().orElseThrow();
        assertThat((String) event.get("changes"))
                .contains("contactEmail", "old@edit.example.com", "new@edit.example.com", "paymentTermsDays")
                .doesNotContain("\"name\"");
    }

    @Test
    void anUnchangedUpdateIsNotSavedOrAudited() {
        JsonNode supplier = create(clerk, "SAME-01", "Same Ltd", null).jsonBody();
        String id = supplier.get("id").asString();

        Response same = update(clerk, id, "Same Ltd", null, 30, 0);

        assertThat(same.jsonBody().get("version").asLong()).isZero();
        assertThat(supplierAudit(id)).extracting(e -> e.get("action")).containsExactly("SUPPLIER_CREATED");
    }

    @Test
    void theSupplierCodeCannotBeChanged() {
        String id = create(clerk, "FIXED-01", "Fixed Ltd", null).jsonBody().get("id").asString();

        Response attempt = api.send("PUT", SUPPLIERS + "/" + id, clerk.token(), clerk.csrfToken(), """
                {"supplierCode":"CHANGED-01","name":"Fixed Ltd","defaultCurrency":"USD",
                 "paymentTermsDays":30,"version":0}""");

        assertThat(attempt.status()).isEqualTo(400);
        assertThat(code(attempt)).isEqualTo("MALFORMED_REQUEST");
    }

    // --- lifecycle ---

    @Test
    void deactivateAndReactivateFollowTheLifecycle() {
        String id = create(clerk, "LIFE-01", "Lifecycle Ltd", null).jsonBody().get("id").asString();

        JsonNode inactive = post(clerk, id, "deactivate").jsonBody();
        assertThat(inactive.get("status").asString()).isEqualTo("INACTIVE");
        assertThat(inactive.get("deactivatedAt").isNull()).isFalse();
        assertThat(code(post(clerk, id, "deactivate"))).isEqualTo("INVALID_STATE");

        JsonNode active = post(clerk, id, "reactivate").jsonBody();
        assertThat(active.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(active.get("deactivatedAt").isNull()).isTrue();
        assertThat(code(post(clerk, id, "reactivate"))).isEqualTo("INVALID_STATE");

        assertThat(supplierAudit(id)).extracting(e -> e.get("action"))
                .containsExactly("SUPPLIER_CREATED", "SUPPLIER_DEACTIVATED", "SUPPLIER_REACTIVATED");
    }

    @Test
    void thereIsNoHardDelete() {
        String id = create(clerk, "KEEP-01", "Keep Ltd", null).jsonBody().get("id").asString();

        Response delete = api.send("DELETE", SUPPLIERS + "/" + id, clerk.token(), clerk.csrfToken(), null);

        assertThat(delete.status()).isEqualTo(405);
        assertThat(api.send("GET", SUPPLIERS + "/" + id, clerk.token(), null, null).status()).isEqualTo(200);
    }

    // --- roles ---

    @Test
    void approverCanReadButNotChangeSuppliers() {
        DemoSession approver = switchTo(clerk, "Approver");
        UUID workspace = TestSessions.workspaceOf(jdbc, approver.token());
        String harbor = jdbc.queryForObject("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code"
                + " = 'HARBOR-01'", String.class, workspace);

        assertThat(api.send("GET", SUPPLIERS, approver.token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("GET", SUPPLIERS + "/" + harbor, approver.token(), null, null).status()).isEqualTo(200);

        Response createAttempt = create(approver, "APPR-01", "Not allowed", null);
        assertThat(createAttempt.status()).isEqualTo(403);
        assertThat(code(createAttempt)).isEqualTo("FORBIDDEN_ROLE");
        assertThat(update(approver, harbor, "Renamed", null, 30, 0).status()).isEqualTo(403);
        assertThat(post(approver, harbor, "deactivate").status()).isEqualTo(403);
    }

    @Test
    void financeManagerHoldsTheClerkRoleAndMayManageSuppliers() {
        DemoSession manager = switchTo(clerk, "Finance Manager");

        assertThat(create(manager, "MGR-01", "Manager Created Ltd", null).status()).isEqualTo(201);
    }

    // --- helpers ---

    private Response create(DemoSession session, String code, String name, String email) {
        String emailJson = email == null ? "null" : "\"" + email + "\"";
        return api.send("POST", SUPPLIERS, session.token(), session.csrfToken(), """
                {"supplierCode":"%s","name":"%s","contactEmail":%s,"defaultCurrency":"EUR","paymentTermsDays":30}"""
                .formatted(code, name, emailJson));
    }

    private Response update(DemoSession session, String id, String name, String email, int terms, long version) {
        String emailJson = email == null ? "null" : "\"" + email + "\"";
        return api.send("PUT", SUPPLIERS + "/" + id, session.token(), session.csrfToken(), """
                {"name":"%s","contactEmail":%s,"defaultCurrency":"EUR","paymentTermsDays":%d,"version":%d}"""
                .formatted(name, emailJson, terms, version));
    }

    private Response post(DemoSession session, String id, String action) {
        return api.send("POST", SUPPLIERS + "/" + id + "/" + action, session.token(), session.csrfToken(), null);
    }

    private DemoSession switchTo(DemoSession session, String title) {
        return DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle(title) + "\"}"));
    }

    private List<String> codes(String query) {
        return api.send("GET", SUPPLIERS + query, clerk.token(), null, null).jsonBody().get("items")
                .findValuesAsString("supplierCode");
    }

    private List<Map<String, Object>> supplierAudit(String supplierId) {
        return jdbc.queryForList("""
                SELECT action, actor_display_name, entity_label, changes::text AS changes FROM audit_logs
                 WHERE entity_type = 'SUPPLIER' AND entity_id = ?::uuid ORDER BY occurred_at, seq""", supplierId);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }
}
