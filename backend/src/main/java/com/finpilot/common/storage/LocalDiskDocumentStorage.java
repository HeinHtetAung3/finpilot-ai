package com.finpilot.common.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import com.finpilot.config.DocumentProperties;

/**
 * Development {@link DocumentStorage}: files under {@code finpilot.documents.local-root}, one directory per
 * workspace. The directory is outside any web root and never served directly; every read goes through the
 * authenticated, workspace-scoped API. Writes go to a temporary file first and are then moved into place, so a
 * crash never leaves a half-written document under a real key.
 */
@Component
@EnableConfigurationProperties(DocumentProperties.class)
public class LocalDiskDocumentStorage implements DocumentStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalDiskDocumentStorage.class);

    private final Path root;

    public LocalDiskDocumentStorage(DocumentProperties properties) {
        this.root = properties.localRoot().toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Cannot create the document storage directory", ex);
        }
        log.info("documents.storage local-disk ready");
    }

    @Override
    public void put(String key, byte[] content) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.write(temp, content);
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            }
            finally {
                Files.deleteIfExists(temp);
            }
        }
        catch (FileAlreadyExistsException ex) {
            throw new IllegalStateException("Storage key already in use", ex);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Could not store the document", ex);
        }
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            return Optional.of(Files.readAllBytes(resolve(key)));
        }
        catch (NoSuchFileException ex) {
            return Optional.empty();
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Could not read the document", ex);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Could not delete the document", ex);
        }
    }

    @Override
    public int deleteWorkspace(UUID workspaceId) {
        Path directory = root.resolve(workspaceId.toString()).normalize();
        if (!directory.getParent().equals(root) || !Files.isDirectory(directory)) {
            return 0;
        }
        int removed = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                Files.deleteIfExists(file);
                removed++;
            }
            Files.deleteIfExists(directory);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Could not delete workspace documents", ex);
        }
        return removed;
    }

    @Override
    public List<StoredObject> list() {
        List<StoredObject> objects = new ArrayList<>();
        try (DirectoryStream<Path> workspaces = Files.newDirectoryStream(root, Files::isDirectory)) {
            for (Path workspace : workspaces) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(workspace, Files::isRegularFile)) {
                    for (Path file : files) {
                        String key = workspace.getFileName() + "/" + file.getFileName();
                        if (DocumentStorage.KEY.matcher(key).matches()) {
                            objects.add(new StoredObject(key, UUID.fromString(workspace.getFileName().toString()),
                                    Files.getLastModifiedTime(file).toInstant()));
                        }
                    }
                }
            }
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Could not list the stored documents", ex);
        }
        return objects;
    }

    /** Validated key → path that is guaranteed to lie inside {@link #root}. */
    private Path resolve(String key) {
        Path path = root.resolve(DocumentStorage.requireValidKey(key)).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        return path;
    }
}
