package com.finpilot.common.storage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Where uploaded document bytes live (docs/security-design.md §10). Business code depends only on this interface: a
 * local-disk implementation now, an S3-compatible private bucket in deployment (Phase 11).
 *
 * <p>Keys are generated here ({@code <workspaceId>/<random UUID>}), never derived from a user's filename, so path
 * traversal is impossible and a whole workspace can be removed at once. Contents are never logged.
 */
public interface DocumentStorage {

    /** {@code <workspace uuid>/<object uuid>}: the only key shape any implementation accepts. */
    Pattern KEY = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
            + "/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    static String newKey(UUID workspaceId) {
        return workspaceId + "/" + UUID.randomUUID();
    }

    static String requireValidKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        return key;
    }

    /** Stores {@code content} under {@code key}; fails if the key already exists. */
    void put(String key, byte[] content);

    /** The stored bytes, or empty when the object does not exist. */
    Optional<byte[]> get(String key);

    /** Removes one object; missing objects are ignored. */
    void delete(String key);

    /** Removes every object of a workspace (cleanup); returns how many were removed. */
    int deleteWorkspace(UUID workspaceId);

    /** Every stored object with its last change, for the orphan sweep. Anything without a valid key is skipped. */
    List<StoredObject> list();

    record StoredObject(String key, UUID workspaceId, Instant modifiedAt) {
    }
}
