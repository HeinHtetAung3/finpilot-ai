package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.ai.provider.SampleDocuments;
import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.RawResponse;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * The upload → read → review → draft flow with the demo reader (BR-13): nothing becomes an invoice without a human,
 * every read value's fate is recorded, files follow their rows, and races have one winner.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class ExtractionIT {

    private static final String EXTRACTIONS = "/api/v1/extractions";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DocumentStorage storage;

    @Autowired
    private SampleDocuments samples;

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
    void aReadingIsOnlyASuggestionWithConfidenceAndCreatesNoInvoice() {
        int before = invoiceCount();

        JsonNode reading = sample("pallet-transport");

        assertThat(reading.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(reading.get("reviewStatus").asString()).isEqualTo("NOT_REVIEWED");
        assertThat(reading.get("simulated").asBoolean()).isTrue();
        assertThat(reading.get("requestedBy").asString()).isEqualTo("Jordan Lee");
        assertThat(reading.get("invoice").isNull()).isTrue();
        assertThat(field(reading, "invoiceNumber").get("confidenceLevel").asString()).isEqualTo("MEDIUM");
        assertThat(field(reading, "lines[0].quantity").get("confidenceLevel").asString()).isEqualTo("LOW");
        assertThat(field(reading, "dueDate").get("confidenceLevel").asString()).isEqualTo("UNKNOWN");
        assertThat(field(reading, "totalAmount").get("confidenceLevel").asString()).isEqualTo("HIGH");
        assertThat(invoiceCount()).isEqualTo(before);
        assertThat(auditActions()).containsExactly("AI_EXTRACTION_REQUESTED");
    }

    @Test
    void confirmingCreatesADraftWithTheDocumentAndRecordsWhatTheHumanChanged() {
        JsonNode reading = sample("pallet-transport");
        String id = reading.get("id").asString();

        Response response = confirm(id, palletInvoice("6", "2026-11-21"));

        assertThat(response.status()).isEqualTo(200);
        JsonNode confirmed = response.jsonBody();
        assertThat(confirmed.get("reviewStatus").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("reviewedBy").asString()).isEqualTo("Jordan Lee");
        assertThat(review(confirmed, "lines[0].quantity")).isEqualTo("CORRECTED:6");
        assertThat(review(confirmed, "dueDate")).isEqualTo("CORRECTED:2026-11-21");
        assertThat(review(confirmed, "invoiceNumber")).isEqualTo("ACCEPTED:");
        assertThat(review(confirmed, "supplierName")).isEqualTo("ACCEPTED:");
        assertThat(review(confirmed, "subtotalAmount")).isEqualTo("ACCEPTED:");
        assertThat(field(confirmed, "lines[0].quantity").get("value").asString()).as("what was read stays")
                .isEqualTo("8");

        String invoiceId = confirmed.get("invoice").get("id").asString();
        JsonNode invoice = get("/api/v1/invoices/" + invoiceId).jsonBody();
        assertThat(invoice.get("status").asString()).isEqualTo("DRAFT");
        assertThat(invoice.get("source").asString()).isEqualTo("AI_EXTRACTION");
        assertThat(invoice.get("matchStatus").asString()).as("matching never runs by itself").isEqualTo("NOT_RUN");
        assertThat(invoice.get("documents").get(0).get("filename").asString()).isEqualTo("pallet-transport.pdf");
        RawResponse file = api.getRaw("/api/v1/invoices/" + invoiceId + "/documents/"
                + invoice.get("documents").get(0).get("id").asString() + "/content", session.token());
        assertThat(file.body()).isEqualTo(samples.byId("pallet-transport").orElseThrow().content());

        assertThat(api.getRaw(EXTRACTIONS + "/" + id + "/preview", session.token()).status()).isEqualTo(404);
        assertThat(storage.get(storageKey(id))).as("the draft owns its own copy").isEmpty();
        String audit = String.join(" ", jdbc.queryForList("SELECT a::text FROM audit_logs a WHERE workspace_id = ?"
                + " AND entity_type = 'AI_EXTRACTION'", String.class, workspace));
        assertThat(audit).contains("2 corrected").doesNotContain("CF-88274").doesNotContain("1285.20");
        assertThat(auditActions()).containsExactly("AI_EXTRACTION_REQUESTED", "INVOICE_CREATED",
                "INVOICE_DOCUMENT_ATTACHED", "AI_EXTRACTION_CONFIRMED");
    }

    @Test
    void theCleanSampleGoesAllTheWayToAMatchingSubmission() {
        JsonNode confirmed = confirm(sample("docking-stations").get("id").asString(), dockingInvoice()).jsonBody();
        String invoice = confirmed.get("invoice").get("id").asString();

        assertThat(confirmed.get("fields").findValuesAsString("reviewState")).containsOnly("ACCEPTED");
        Response submitted = post("/api/v1/invoices/" + invoice + "/submit", null);

        assertThat(submitted.status()).isEqualTo(201);
        assertThat(submitted.jsonBody().get("evidence").get("outcome").asString()).isEqualTo("MATCHED");
    }

    @Test
    void anUnconfirmedMistakeIsStillCaughtByMatching() {
        // The human confirms the wrongly read 8 instead of the printed 6: matching does not trust the reading.
        JsonNode confirmed = confirm(sample("pallet-transport").get("id").asString(), palletInvoice("8", null))
                .jsonBody();

        Response submitted = post("/api/v1/invoices/" + confirmed.get("invoice").get("id").asString() + "/submit",
                null);

        assertThat(submitted.status()).isEqualTo(422);
        assertThat(submitted.jsonBody().get("matchingResult").get("discrepancies").findValuesAsString("code"))
                .contains("QUANTITY_EXCEEDS_RECEIPTS", "TOTAL_MISMATCH");
    }

    @Test
    void confirmationUsesTheSameRulesAsManualEntryAndChangesNothingWhenRefused() {
        String id = sample("docking-stations").get("id").asString();
        int before = invoiceCount();

        assertThat(confirm(id, dockingInvoice().replace("\"invoiceNumber\":\"BP-2026-0455\"",
                "\"invoiceNumber\":\"\"")).status()).isEqualTo(400);
        assertThat(code(confirm(id, dockingInvoice().replace(supplierId("BLUEPEAK-03"), UUID.randomUUID()
                .toString())))).isEqualTo("REFERENCE_NOT_FOUND");
        assertThat(code(confirm(id, dockingInvoice().replace(supplierId("BLUEPEAK-03"), supplierId("ORBIT-04")))))
                .isEqualTo("SUPPLIER_INACTIVE");
        assertThat(confirm(id, dockingInvoice().replaceFirst("\\{", "{\"version\":0,")).status()).isEqualTo(400);

        assertThat(invoiceCount()).isEqualTo(before);
        assertThat(get(EXTRACTIONS + "/" + id).jsonBody().get("reviewStatus").asString()).isEqualTo("NOT_REVIEWED");
        assertThat(api.getRaw(EXTRACTIONS + "/" + id + "/preview", session.token()).status()).isEqualTo(200);
    }

    @Test
    void thePreviewIsSandboxedAndOnlyForReview() {
        String id = sample("docking-stations").get("id").asString();

        RawResponse preview = api.getRaw(EXTRACTIONS + "/" + id + "/preview", session.token());

        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.header("Content-Type")).isEqualTo("application/pdf");
        assertThat(preview.header("Content-Security-Policy")).contains("sandbox");
        assertThat(preview.header("X-Frame-Options")).isEqualTo("SAMEORIGIN");
        assertThat(preview.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(preview.header("Cache-Control")).contains("no-store");
        assertThat(api.getRaw(EXTRACTIONS + "/" + id, session.token()).header("X-Frame-Options")).isEqualTo("DENY");
    }

    @Test
    void discardingRemovesTheFileAndIsFinal() {
        String id = sample("docking-stations").get("id").asString();

        JsonNode discarded = post(EXTRACTIONS + "/" + id + "/discard", null).jsonBody();

        assertThat(discarded.get("reviewStatus").asString()).isEqualTo("DISCARDED");
        assertThat(discarded.get("documentAvailable").asBoolean()).isFalse();
        assertThat(storage.get(storageKey(id))).isEmpty();
        assertThat(code(confirm(id, dockingInvoice()))).isEqualTo("INVALID_STATE");
        assertThat(code(post(EXTRACTIONS + "/" + id + "/discard", null))).isEqualTo("INVALID_STATE");
        assertThat(auditActions()).containsExactly("AI_EXTRACTION_REQUESTED", "AI_EXTRACTION_DISCARDED");
    }

    @Test
    void theDemoReaderDoesNotPretendToReadOtherDocuments() {
        Response response = api.upload(EXTRACTIONS, session.token(), session.csrfToken(), "own.pdf",
                "application/pdf", "%PDF-1.4\n% some other synthetic invoice\n%%EOF\n".getBytes());

        assertThat(response.status()).isEqualTo(201);
        JsonNode reading = response.jsonBody();
        assertThat(reading.get("status").asString()).isEqualTo("FAILED");
        assertThat(reading.get("errorCode").asString()).isEqualTo("NOT_A_SAMPLE");
        assertThat(reading.get("errorMessage").asString()).contains("manually");
        assertThat(reading.get("fields")).isEmpty();
        assertThat(storage.get(storageKey(reading.get("id").asString()))).as("nothing to review, nothing kept")
                .isEmpty();
        assertThat(code(confirm(reading.get("id").asString(), dockingInvoice()))).isEqualTo("INVALID_STATE");
    }

    @Test
    void aSampleIsRecognisedByContentWhateverItsName() {
        JsonNode reading = api.upload(EXTRACTIONS, session.token(), session.csrfToken(), "../../scan<1>.pdf",
                "image/png", samples.byId("docking-stations").orElseThrow().content()).jsonBody();

        assertThat(reading.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(reading.get("mediaType").asString()).isEqualTo("application/pdf");
        assertThat(reading.get("filename").asString()).isEqualTo("scan_1_.pdf");
    }

    @Test
    void uploadsFollowTheDocumentRules() {
        assertThat(code(upload(new byte[0]))).isEqualTo("EMPTY_FILE");
        assertThat(code(upload("<html><script>alert(1)</script>".getBytes()))).isEqualTo("UNSUPPORTED_FILE_TYPE");
        byte[] large = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy("%PDF-".getBytes(), 0, large, 0, 5);
        assertThat(code(upload(large))).isEqualTo("FILE_TOO_LARGE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extraction_runs WHERE workspace_id = ?",
                Integer.class, workspace)).isZero();
        assertThat(remaining()).as("a refused file uses no quota").isEqualTo(10);
    }

    @Test
    void approversReadButDoNotStartConfirmOrDiscard() {
        String id = sample("docking-stations").get("id").asString();
        String body = dockingInvoice();
        session = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", session.token(),
                session.csrfToken(), "{\"actorId\":\"" + session.actorIdWithTitle("Approver") + "\"}"));

        assertThat(get(EXTRACTIONS + "/" + id).status()).isEqualTo(200);
        assertThat(get(EXTRACTIONS + "/options").status()).isEqualTo(200);
        assertThat(post(EXTRACTIONS + "/samples/docking-stations", null).status()).isEqualTo(403);
        assertThat(upload("%PDF-1.4".getBytes()).status()).isEqualTo(403);
        assertThat(confirm(id, body).status()).isEqualTo(403);
        assertThat(post(EXTRACTIONS + "/" + id + "/discard", null).status()).isEqualTo(403);
    }

    @Test
    void theWorkspaceQuotaStopsFurtherReadingsButNotManualEntry() {
        for (int i = 10; i > 0; i--) {
            assertThat(remaining()).isEqualTo(i);
            sample("docking-stations");
        }

        Response refused = post(EXTRACTIONS + "/samples/docking-stations", null);

        assertThat(refused.status()).isEqualTo(429);
        assertThat(code(refused)).isEqualTo("AI_QUOTA_EXCEEDED");
        assertThat(remaining()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_usage_records WHERE workspace_id = ?"
                + " AND outcome = 'REJECTED_QUOTA'", Integer.class, workspace)).isEqualTo(1);
        assertThat(post("/api/v1/invoices", dockingInvoice()).status()).isEqualTo(201);
    }

    @Test
    void listIsNewestFirstAndFiltersByReview() {
        String first = sample("docking-stations").get("id").asString();
        String second = sample("pallet-transport").get("id").asString();
        post(EXTRACTIONS + "/" + first + "/discard", null);

        assertThat(ids("")).containsExactly(second, first);
        assertThat(ids("?reviewStatus=NOT_REVIEWED")).containsExactly(second);
        assertThat(ids("?reviewStatus=DISCARDED")).containsExactly(first);
        assertThat(code(get(EXTRACTIONS + "?reviewStatus=MAYBE"))).isEqualTo("INVALID_FILTER");
        assertThat(code(post(EXTRACTIONS + "/samples/unknown", null))).isEqualTo("NOT_FOUND");
    }

    @Test
    void aReadingLeftPendingByACrashEndsInsteadOfHanging() {
        String id = sample("docking-stations").get("id").asString();
        jdbc.update("DELETE FROM ai_extracted_fields WHERE extraction_run_id = ?::uuid", id);
        jdbc.update("UPDATE ai_extraction_runs SET status = 'PENDING', structured_output = NULL,"
                + " completed_at = NULL WHERE id = ?::uuid", id);
        assertThat(get(EXTRACTIONS + "/" + id).jsonBody().get("status").asString()).isEqualTo("PENDING");
        assertThat(code(confirm(id, dockingInvoice()))).isEqualTo("INVALID_STATE");

        jdbc.update("UPDATE ai_extraction_runs SET created_at = now() - interval '5 minutes' WHERE id = ?::uuid", id);

        JsonNode given = get(EXTRACTIONS + "/" + id).jsonBody();
        assertThat(given.get("status").asString()).isEqualTo("TIMED_OUT");
        assertThat(given.get("errorCode").asString()).isEqualTo("INTERRUPTED");
    }

    @Test
    void theDraftOfAReadingCanStillBeDiscarded() {
        String id = sample("docking-stations").get("id").asString();
        String invoice = confirm(id, dockingInvoice()).jsonBody().get("invoice").get("id").asString();

        assertThat(api.send("DELETE", "/api/v1/invoices/" + invoice, session.token(), session.csrfToken(), null)
                .status()).isEqualTo(204);

        JsonNode reading = get(EXTRACTIONS + "/" + id).jsonBody();
        assertThat(reading.get("reviewStatus").asString()).isEqualTo("CONFIRMED");
        assertThat(reading.get("invoice").isNull()).isTrue();
    }

    @Test
    void twoConfirmationsAtOnceCreateOneDraft() throws Exception {
        String id = sample("docking-stations").get("id").asString();
        String body = dockingInvoice();
        int before = invoiceCount();

        List<Integer> statuses = race(() -> confirm(id, body).status(), () -> confirm(id, body).status());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(invoiceCount()).isEqualTo(before + 1);
    }

    @Test
    void confirmAndDiscardAtOnceHaveOneWinner() throws Exception {
        String id = sample("docking-stations").get("id").asString();
        String body = dockingInvoice();
        int before = invoiceCount();

        List<Integer> statuses = race(() -> confirm(id, body).status(),
                () -> post(EXTRACTIONS + "/" + id + "/discard", null).status());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(invoiceCount()).isEqualTo(before + (statuses.get(0) == 200 ? 1 : 0));
    }

    @Test
    void theDatabaseRejectsInconsistentReviews() {
        String id = sample("docking-stations").get("id").asString();

        assertThatThrownBy(() -> jdbc.update("UPDATE ai_extraction_runs SET review_status = 'CONFIRMED'"
                + " WHERE id = ?::uuid", id)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_ai_extraction_runs_reviewed");
        assertThatThrownBy(() -> jdbc.update("UPDATE ai_extraction_runs SET invoice_id = (SELECT id FROM invoices"
                + " WHERE workspace_id = ? LIMIT 1) WHERE id = ?::uuid", workspace, id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ck_ai_extraction_runs_invoice");
        assertThatThrownBy(() -> jdbc.update("UPDATE ai_extracted_fields SET review_state = 'CORRECTED'"
                + " WHERE extraction_run_id = ?::uuid", id)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_ai_extracted_fields_corrected");
    }

    @Test
    void usageSurvivesItsWorkspaceSoAResetDoesNotRefundTheDay() {
        sample("docking-stations");
        int total = jdbc.queryForObject("SELECT count(*) FROM ai_usage_records", Integer.class);

        assertThat(jdbc.update("DELETE FROM demo_workspaces WHERE id = ?", workspace)).isEqualTo(1);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_usage_records", Integer.class)).isEqualTo(total);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extraction_runs WHERE workspace_id = ?",
                Integer.class, workspace)).isZero();
    }

    // --- helpers ---

    private JsonNode sample(String id) {
        Response response = post(EXTRACTIONS + "/samples/" + id, null);
        assertThat(response.status()).isEqualTo(201);
        return response.jsonBody();
    }

    private String dockingInvoice() {
        return invoice("BLUEPEAK-03", "PO-000003", "BP-2026-0455", "2026-10-20", "2026-11-19", "USD", "500.00",
                "40.00", "540.00", "USB-C laptop docking station", "5", "100.00");
    }

    private String palletInvoice(String quantity, String dueDate) {
        return invoice("COPPER-02", "PO-000002", "CF-88274", "2026-10-22", dueDate, "EUR", "1080.00", "205.20",
                "1285.20", "Pallet transport, Berlin to Hamburg (fictional route)", quantity, "180.00");
    }

    private String invoice(String supplier, String po, String number, String date, String dueDate, String currency,
            String subtotal, String tax, String total, String description, String quantity, String price) {
        return """
                {"supplierId":"%s","purchaseOrderId":"%s","invoiceNumber":"%s","invoiceDate":"%s","dueDate":%s,
                 "currency":"%s","subtotalAmount":"%s","taxAmount":"%s","totalAmount":"%s",
                 "lines":[{"purchaseOrderItemId":"%s","description":"%s","quantity":"%s","unitPrice":"%s"}]}"""
                .formatted(supplierId(supplier), one("SELECT id::text FROM purchase_orders WHERE workspace_id = ?"
                        + " AND po_number = ?", workspace, po), number, date,
                        dueDate == null ? "null" : "\"" + dueDate + "\"", currency, subtotal, tax, total,
                        one("SELECT i.id::text FROM purchase_order_items i JOIN purchase_orders p"
                                + " ON p.id = i.purchase_order_id WHERE p.workspace_id = ? AND p.po_number = ?"
                                + " ORDER BY i.line_number LIMIT 1", workspace, po), description, quantity, price);
    }

    private String supplierId(String code) {
        return one("SELECT id::text FROM suppliers WHERE workspace_id = ? AND supplier_code = ?", workspace, code);
    }

    private Response confirm(String id, String body) {
        return post(EXTRACTIONS + "/" + id + "/confirm", body);
    }

    private Response upload(byte[] content) {
        return api.upload(EXTRACTIONS, session.token(), session.csrfToken(), "file.pdf", "application/pdf", content);
    }

    private Response post(String path, String body) {
        return api.send("POST", path, session.token(), session.csrfToken(), body);
    }

    private Response get(String path) {
        return api.send("GET", path, session.token(), null, null);
    }

    private int remaining() {
        return get(EXTRACTIONS + "/options").jsonBody().get("remaining").asInt();
    }

    private List<String> ids(String query) {
        List<String> ids = new ArrayList<>();
        get(EXTRACTIONS + query).jsonBody().get("items").forEach(item -> ids.add(item.get("id").asString()));
        return ids;
    }

    private static JsonNode field(JsonNode reading, String path) {
        for (JsonNode field : reading.get("fields")) {
            if (field.get("path").asString().equals(path)) {
                return field;
            }
        }
        throw new AssertionError("No field " + path);
    }

    private static String review(JsonNode reading, String path) {
        JsonNode field = field(reading, path);
        return field.get("reviewState").asString() + ":"
                + (field.get("correctedValue").isNull() ? "" : field.get("correctedValue").asString());
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }

    private String storageKey(String runId) {
        return one("SELECT d.storage_key FROM ai_extraction_documents d JOIN ai_extraction_runs r"
                + " ON r.extraction_document_id = d.id WHERE r.id = ?::uuid", runId);
    }

    private int invoiceCount() {
        return jdbc.queryForObject("SELECT count(*) FROM invoices WHERE workspace_id = ?", Integer.class, workspace);
    }

    private List<String> auditActions() {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE workspace_id = ? AND action NOT IN"
                + " ('WORKSPACE_SEEDED', 'SESSION_STARTED') ORDER BY occurred_at, seq", String.class, workspace);
    }

    private String one(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> call : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
        finally {
            pool.shutdownNow();
        }
    }
}
