package com.finpilot.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.finpilot.config.DocumentProperties;

/** The local-disk storage on a temporary directory: round trip, key validation (no traversal), workspace removal. */
class LocalDiskDocumentStorageTest {

    @TempDir
    Path root;

    private LocalDiskDocumentStorage storage;
    private final UUID workspace = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        storage = new LocalDiskDocumentStorage(new DocumentProperties(root.resolve("docs"), 5_242_880, 3));
    }

    @Test
    void storesReadsAndDeletes() {
        String key = DocumentStorage.newKey(workspace);

        storage.put(key, new byte[] {1, 2, 3});

        assertThat(storage.get(key)).hasValueSatisfying(b -> assertThat(b).containsExactly(1, 2, 3));
        assertThat(root.resolve("docs").resolve(key)).exists();
        storage.delete(key);
        assertThat(storage.get(key)).isEmpty();
        storage.delete(key); // idempotent
    }

    @ParameterizedTest
    @ValueSource(strings = {"../outside", "/etc/passwd", "C:\\Windows\\win.ini", "a/b",
            "11111111-1111-1111-1111-111111111111/../../x", "11111111-1111-1111-1111-111111111111",
            "11111111-1111-1111-1111-111111111111/22222222-2222-2222-2222-222222222222/x", ""})
    void onlyGeneratedKeysAreAccepted(String key) {
        assertThatThrownBy(() -> storage.put(key, new byte[] {1})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.get(key)).isInstanceOf(IllegalArgumentException.class);
        assertThat(root.resolve("outside")).doesNotExist();
    }

    @Test
    void removesAWholeWorkspaceAndNothingElse() throws Exception {
        UUID other = UUID.randomUUID();
        storage.put(DocumentStorage.newKey(workspace), new byte[] {1});
        storage.put(DocumentStorage.newKey(workspace), new byte[] {2});
        String kept = DocumentStorage.newKey(other);
        storage.put(kept, new byte[] {3});

        assertThat(storage.deleteWorkspace(workspace)).isEqualTo(2);

        assertThat(root.resolve("docs").resolve(workspace.toString())).doesNotExist();
        assertThat(storage.get(kept)).isPresent();
        assertThat(storage.deleteWorkspace(UUID.randomUUID())).isZero();
        try (var files = Files.list(root.resolve("docs").resolve(other.toString()))) {
            assertThat(files.filter(p -> p.getFileName().toString().endsWith(".tmp"))).isEmpty();
        }
    }
}
