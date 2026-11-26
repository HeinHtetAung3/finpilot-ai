package com.finpilot.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.health.contributor.Status;

import com.finpilot.config.DocumentProperties;

/** UP only when the document folder exists and can be written; the probe file is cleaned up. */
class DocumentStorageHealthIndicatorTest {

    @TempDir
    Path temp;

    @Test
    void aWritableFolderIsUpAndKeepsNoProbeFile() throws Exception {
        assertThat(indicator(temp).health().getStatus()).isEqualTo(Status.UP);
        try (var files = Files.list(temp)) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    void aMissingFolderIsDown() {
        assertThat(indicator(temp.resolve("missing")).health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void aFileInsteadOfAFolderIsDown() throws Exception {
        assertThat(indicator(Files.createFile(temp.resolve("not-a-folder"))).health().getStatus())
                .isEqualTo(Status.DOWN);
    }

    private static DocumentStorageHealthIndicator indicator(Path root) {
        return new DocumentStorageHealthIndicator(new DocumentProperties(root, 5_242_880, 3));
    }
}
