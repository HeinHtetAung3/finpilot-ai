package com.finpilot.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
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

import com.finpilot.common.storage.DocumentStorage;
import com.finpilot.config.DocumentProperties;
import com.finpilot.demo.application.OrphanDocumentSweep;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.TestSessions;

/**
 * The orphan sweep removes old files that no row points to, and nothing else: attached documents, documents waiting
 * for review and every file newer than the grace period survive.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class OrphanDocumentSweepIT {

    private static final byte[] PDF = "%PDF-1.4\n% synthetic sweep test\n%%EOF\n".getBytes();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DocumentStorage storage;

    @Autowired
    private DocumentProperties properties;

    @Autowired
    private OrphanDocumentSweep sweep;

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
    void onlyOldFilesWithoutARowAreRemoved() throws Exception {
        String attached = attachDocument();
        String waiting = uploadForReading();
        String orphan = put(workspace, true);
        String freshOrphan = put(workspace, false);
        UUID goneWorkspace = UUID.randomUUID();
        String orphanOfGoneWorkspace = put(goneWorkspace, true);
        age(attached);
        age(waiting);

        sweep.sweep();

        assertThat(storage.get(attached)).as("attached to an invoice").isPresent();
        assertThat(storage.get(waiting)).as("waiting for review").isPresent();
        assertThat(storage.get(freshOrphan)).as("within the grace period").isPresent();
        assertThat(storage.get(orphan)).as("no row points to it").isEmpty();
        assertThat(storage.get(orphanOfGoneWorkspace)).as("its workspace is gone").isEmpty();
        assertThat(Files.exists(root().resolve(goneWorkspace.toString()))).as("folder removed").isFalse();
    }

    @Test
    void aRecentFileKeepsTheFolderOfADeletedWorkspace() throws Exception {
        UUID goneWorkspace = UUID.randomUUID();
        String old = put(goneWorkspace, true);
        String fresh = put(goneWorkspace, false);

        sweep.sweep();

        assertThat(storage.get(old)).isEmpty();
        assertThat(storage.get(fresh)).as("may belong to an upload not committed yet").isPresent();
    }

    // --- helpers ---

    private String attachDocument() {
        String invoice = jdbc.queryForObject("SELECT id::text FROM invoices WHERE workspace_id = ?"
                + " AND reference = 'AP-000001'", String.class, workspace);
        assertThat(api.upload("/api/v1/invoices/" + invoice + "/documents", session.token(), session.csrfToken(),
                "invoice.pdf", "application/pdf", PDF).status()).isEqualTo(201);
        return jdbc.queryForObject("SELECT storage_key FROM invoice_documents WHERE workspace_id = ?",
                String.class, workspace);
    }

    private String uploadForReading() {
        // A bundled sample: the demo reader reads it, so its document stays until the reading is reviewed.
        assertThat(api.send("POST", "/api/v1/extractions/samples/docking-stations", session.token(),
                session.csrfToken(), null).status()).isEqualTo(201);
        return jdbc.queryForObject("SELECT storage_key FROM ai_extraction_documents WHERE workspace_id = ?",
                String.class, workspace);
    }

    private String put(UUID owner, boolean old) throws Exception {
        String key = DocumentStorage.newKey(owner);
        storage.put(key, PDF);
        if (old) {
            age(key);
        }
        return key;
    }

    /** Makes a file older than the grace period. */
    private void age(String key) throws Exception {
        Files.setLastModifiedTime(root().resolve(key),
                FileTime.from(Instant.now().minus(Duration.ofHours(2))));
    }

    private Path root() {
        return properties.localRoot().toAbsolutePath().normalize();
    }
}
