package com.finpilot.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.common.storage.StorageTransactions;
import com.finpilot.demo.application.WorkspaceCleanupService;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.RawResponse;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/**
 * Invoice documents against real PostgreSQL and the local-disk storage (security-design §10, BD-11/BD-17): type by
 * magic bytes, size and count limits, duplicate files, safe download and preview headers, removal with draft discard
 * and workspace cleanup, and file/row consistency on rollback.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class InvoiceDocumentIT {

    private static final byte[] PDF = "%PDF-1.4\n% synthetic test invoice\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DocumentStorage storage;

    @Autowired
    private WorkspaceCleanupService cleanup;

    @Autowired
    private TransactionTemplate tx;

    private DemoApiClient api;
    private DemoSession clerk;
    private UUID workspace;
    private String invoice;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        clerk = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, clerk.token());
        invoice = jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ? AND reference = 'AP-000001'",
                String.class, workspace);
    }

    @Test
    void uploadStoresTheFileUnderARandomKeyAndListsItOnTheInvoice() {
        Response uploaded = upload(invoice, "../../scan <1>.pdf", "application/pdf", PDF);

        assertThat(uploaded.status()).isEqualTo(201);
        JsonNode document = uploaded.jsonBody();
        assertThat(document.get("filename").asString()).isEqualTo("scan _1_.pdf");
        assertThat(document.get("mediaType").asString()).isEqualTo("application/pdf");
        assertThat(document.get("sizeBytes").asLong()).isEqualTo(PDF.length);

        String key = storageKey(document.get("id").asString());
        assertThat(key).startsWith(workspace + "/").doesNotContain("scan");
        assertThat(storage.get(key)).hasValueSatisfying(b -> assertThat(b).isEqualTo(PDF));

        JsonNode detail = api.send("GET", "/api/v1/invoices/" + invoice, clerk.token(), null, null).jsonBody();
        assertThat(detail.get("documents").findValuesAsString("filename")).containsExactly("scan _1_.pdf");
        JsonNode history = api.send("GET", "/api/v1/invoices/" + invoice + "/history", clerk.token(), null, null)
                .jsonBody();
        assertThat(history.findValuesAsString("action")).containsExactly("INVOICE_DOCUMENT_ATTACHED");
        assertThat(history.get(0).get("summary").asString()).contains("PDF").doesNotContain("synthetic test invoice");
    }

    @Test
    void theTypeIsDecidedByTheContentNeverByNameOrClaimedType() {
        Response html = upload(invoice, "invoice.pdf", "application/pdf",
                "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
        assertThat(html.status()).isEqualTo(415);
        assertThat(code(html)).isEqualTo("UNSUPPORTED_FILE_TYPE");

        Response png = upload(invoice, "looks-like.pdf", "application/pdf", PNG);
        assertThat(png.status()).isEqualTo(201);
        assertThat(png.jsonBody().get("mediaType").asString()).isEqualTo("image/png");
    }

    @Test
    void emptyOversizedTooManyAndDuplicateFilesAreRejected() {
        assertThat(code(upload(invoice, "empty.pdf", "application/pdf", new byte[0]))).isEqualTo("EMPTY_FILE");

        byte[] big = Arrays.copyOf(PDF, 5 * 1024 * 1024 + 1);
        Response tooBig = upload(invoice, "big.pdf", "application/pdf", big);
        assertThat(tooBig.status()).isEqualTo(413);
        assertThat(code(tooBig)).isEqualTo("FILE_TOO_LARGE");

        byte[] exactlyFive = Arrays.copyOf(PDF, 5 * 1024 * 1024);
        assertThat(upload(invoice, "max.pdf", "application/pdf", exactlyFive).status()).isEqualTo(201);
        Response duplicate = upload(invoice, "max-again.pdf", "application/pdf", exactlyFive);
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(code(duplicate)).isEqualTo("DUPLICATE_DOCUMENT");

        assertThat(upload(invoice, "2.pdf", "application/pdf", variant(2)).status()).isEqualTo(201);
        assertThat(upload(invoice, "3.pdf", "application/pdf", variant(3)).status()).isEqualTo(201);
        Response fourth = upload(invoice, "4.pdf", "application/pdf", variant(4));
        assertThat(fourth.status()).isEqualTo(409);
        assertThat(code(fourth)).isEqualTo("DOCUMENT_LIMIT_REACHED");
        assertThat(documentCount(invoice)).isEqualTo(3);
    }

    @Test
    void downloadsAreAttachmentsAndPreviewsAreSandboxedAndOnlySelfFramable() {
        String id = upload(invoice, "Rechnung März.pdf", "application/pdf", PDF).jsonBody().get("id").asString();
        String base = "/api/v1/invoices/" + invoice + "/documents/" + id;

        RawResponse download = api.getRaw(base + "/content", clerk.token());
        assertThat(download.status()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(PDF);
        assertThat(download.header("Content-Type")).isEqualTo("application/pdf");
        assertThat(download.header("Content-Disposition")).startsWith("attachment")
                .contains("filename*=UTF-8''Rechnung%20M%C3%A4rz.pdf");
        assertThat(download.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(download.header("Cache-Control")).contains("no-store");
        assertThat(download.header("Content-Security-Policy")).startsWith("sandbox");
        assertThat(download.header("X-Frame-Options")).isEqualTo("DENY");

        RawResponse preview = api.getRaw(base + "/preview", clerk.token());
        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.header("Content-Disposition")).startsWith("inline");
        assertThat(preview.header("Content-Security-Policy")).startsWith("sandbox").contains("frame-ancestors 'self'");
        assertThat(preview.header("X-Frame-Options")).isEqualTo("SAMEORIGIN");

        assertThat(api.getRaw(base + "/content", null).status()).as("no session").isEqualTo(401);
        assertThat(api.getRaw("/api/v1/invoices/" + invoice + "/documents/" + UUID.randomUUID() + "/content",
                clerk.token()).status()).isEqualTo(404);
        // Other API responses stay unframable.
        assertThat(api.getRaw("/api/v1/invoices/" + invoice, clerk.token()).header("X-Frame-Options"))
                .isEqualTo("DENY");
    }

    @Test
    void removingADocumentDeletesItsFileAfterTheCommit() {
        String id = upload(invoice, "a.pdf", "application/pdf", PDF).jsonBody().get("id").asString();
        String key = storageKey(id);

        assertThat(api.send("DELETE", "/api/v1/invoices/" + invoice + "/documents/" + id, clerk.token(),
                clerk.csrfToken(), null).status()).isEqualTo(204);

        assertThat(documentCount(invoice)).isZero();
        assertThat(storage.get(key)).isEmpty();
        assertThat(api.send("GET", "/api/v1/invoices/" + invoice + "/history", clerk.token(), null, null)
                .jsonBody().findValuesAsString("action"))
                .containsExactly("INVOICE_DOCUMENT_ATTACHED", "INVOICE_DOCUMENT_REMOVED");
    }

    @Test
    void submittedInvoicesKeepTheirDocuments() {
        String id = upload(invoice, "a.pdf", "application/pdf", PDF).jsonBody().get("id").asString();
        jdbc.update("UPDATE invoices SET status = 'PENDING_APPROVAL' WHERE id = ?::uuid", invoice);

        assertThat(code(upload(invoice, "b.pdf", "application/pdf", variant(2)))).isEqualTo("INVALID_STATE");
        assertThat(code(api.send("DELETE", "/api/v1/invoices/" + invoice + "/documents/" + id, clerk.token(),
                clerk.csrfToken(), null))).isEqualTo("INVALID_STATE");
        assertThat(api.getRaw("/api/v1/invoices/" + invoice + "/documents/" + id + "/content", clerk.token())
                .status()).as("still readable").isEqualTo(200);
    }

    @Test
    void discardingADraftRemovesItsDocumentsAndFiles() {
        String key = storageKey(upload(invoice, "a.pdf", "application/pdf", PDF).jsonBody().get("id").asString());

        assertThat(api.send("DELETE", "/api/v1/invoices/" + invoice, clerk.token(), clerk.csrfToken(), null)
                .status()).isEqualTo(204);

        assertThat(storage.get(key)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice_documents WHERE workspace_id = ?", Integer.class,
                workspace)).isZero();
    }

    @Test
    void workspaceCleanupRemovesTheWorkspacesFiles() {
        String key = storageKey(upload(invoice, "a.pdf", "application/pdf", PDF).jsonBody().get("id").asString());
        jdbc.update("UPDATE demo_workspaces SET status = 'EXPIRED', created_at = now() - interval '6 hours',"
                + " expires_at = now() - interval '5 hours' WHERE id = ?", workspace);

        cleanup.cleanUp();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM demo_workspaces WHERE id = ?", Integer.class, workspace))
                .isZero();
        assertThat(storage.get(key)).as("file removed after the cleanup commit").isEmpty();
    }

    @Test
    void aFileWrittenInARolledBackTransactionIsRemovedAgain() {
        String key = DocumentStorage.newKey(workspace);

        tx.executeWithoutResult(status -> {
            storage.put(key, PDF);
            StorageTransactions.deleteOnRollback(storage, key);
            status.setRollbackOnly();
        });

        assertThat(storage.get(key)).isEmpty();
    }

    @Test
    void approverCanReadButNotChangeDocuments() {
        String id = upload(invoice, "a.pdf", "application/pdf", PDF).jsonBody().get("id").asString();
        DemoSession approver = DemoSession.from(api.send("PUT", "/api/v1/demo/session/actor", clerk.token(),
                clerk.csrfToken(), "{\"actorId\":\"" + clerk.actorIdWithTitle("Approver") + "\"}"));

        assertThat(api.getRaw("/api/v1/invoices/" + invoice + "/documents/" + id + "/preview", approver.token())
                .status()).isEqualTo(200);
        assertThat(api.upload("/api/v1/invoices/" + invoice + "/documents", approver.token(), approver.csrfToken(),
                "b.pdf", "application/pdf", variant(2)).status()).isEqualTo(403);
        assertThat(api.send("DELETE", "/api/v1/invoices/" + invoice + "/documents/" + id, approver.token(),
                approver.csrfToken(), null).status()).isEqualTo(403);
    }

    @Test
    void uploadsNeedTheCsrfToken() {
        assertThat(api.upload("/api/v1/invoices/" + invoice + "/documents", clerk.token(), null, "a.pdf",
                "application/pdf", PDF).status()).isEqualTo(403);
        assertThat(documentCount(invoice)).isZero();
    }

    // --- helpers ---

    private Response upload(String invoiceId, String filename, String claimedType, byte[] content) {
        return api.upload("/api/v1/invoices/" + invoiceId + "/documents", clerk.token(), clerk.csrfToken(), filename,
                claimedType, content);
    }

    /** A different valid PDF each time (so duplicate detection does not trigger). */
    private static byte[] variant(int n) {
        return ("%PDF-1.4\n% variant " + n + "\n%%EOF\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static String code(Response response) {
        return response.jsonBody().get("code").asString();
    }

    private String storageKey(String documentId) {
        return jdbc.queryForObject("SELECT storage_key FROM invoice_documents WHERE id = ?::uuid", String.class,
                documentId);
    }

    private int documentCount(String invoiceId) {
        return jdbc.queryForObject("SELECT count(*) FROM invoice_documents WHERE invoice_id = ?::uuid",
                Integer.class, invoiceId);
    }
}
