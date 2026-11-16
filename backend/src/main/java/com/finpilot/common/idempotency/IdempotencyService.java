package com.finpilot.common.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.web.ApiException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Makes a create operation safe to retry with the same {@code Idempotency-Key} (docs/api-design.md §2.6).
 *
 * <ol>
 *   <li>Claim the key with {@code INSERT … ON CONFLICT DO NOTHING} in the caller's transaction. A concurrent request
 *       with the same key blocks on the primary key until the first one commits or rolls back.</li>
 *   <li>Claimed → run the action and store its response in the same transaction.</li>
 *   <li>Already claimed with the same request → replay the stored response (the action does not run again).</li>
 *   <li>Already claimed with a different request → {@code 409 IDEMPOTENCY_KEY_REUSED}.</li>
 * </ol>
 * If the action fails, the transaction rolls back and the key is released, so a corrected retry can succeed.
 * Keys are scoped to the workspace: another visitor using the same key value is unaffected.
 */
@Service
public class IdempotencyService {

    private static final Pattern KEY_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public IdempotencyService(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param requestFingerprint method + path + canonical body of the request (hashed, never stored as text)
     * @param successStatus      HTTP status to store and replay for a successful action
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public <T> IdempotentResult<T> execute(UUID workspaceId, String key, String requestFingerprint,
            int successStatus, Class<T> responseType, Supplier<T> action) {
        if (key == null || !KEY_FORMAT.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 8–64 characters of letters, digits, '-' or '_'.");
        }
        byte[] requestHash = sha256(requestFingerprint);

        int claimed = jdbc.sql("""
                INSERT INTO idempotency_keys (workspace_id, idempotency_key, request_hash)
                VALUES (:workspaceId, :key, :hash)
                ON CONFLICT (workspace_id, idempotency_key) DO NOTHING
                """)
                .param("workspaceId", workspaceId)
                .param("key", key)
                .param("hash", requestHash)
                .update();

        if (claimed == 0) {
            return replay(workspaceId, key, requestHash, responseType);
        }

        T response = action.get();
        jdbc.sql("""
                UPDATE idempotency_keys SET response_status = :status, response_body = CAST(:body AS jsonb)
                 WHERE workspace_id = :workspaceId AND idempotency_key = :key
                """)
                .param("status", successStatus)
                .param("body", json.writeValueAsString(response))
                .param("workspaceId", workspaceId)
                .param("key", key)
                .update();
        return new IdempotentResult<>(response, successStatus, false);
    }

    private <T> IdempotentResult<T> replay(UUID workspaceId, String key, byte[] requestHash, Class<T> type) {
        StoredResponse stored = jdbc.sql("""
                SELECT request_hash, response_status, response_body::text AS body
                  FROM idempotency_keys WHERE workspace_id = :workspaceId AND idempotency_key = :key
                """)
                .param("workspaceId", workspaceId)
                .param("key", key)
                .query((rs, n) -> new StoredResponse(rs.getBytes("request_hash"),
                        (Integer) rs.getObject("response_status"), rs.getString("body")))
                .single();

        if (!MessageDigest.isEqual(stored.requestHash(), requestHash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for a different request.");
        }
        return Optional.ofNullable(stored.status())
                .map(status -> new IdempotentResult<>(json.readValue(stored.body(), type), status, true))
                // The claiming transaction committed without a response: cannot happen through execute().
                .orElseThrow(() -> new IllegalStateException("Idempotency key claimed without a stored response"));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record StoredResponse(byte[] requestHash, Integer status, String body) {
    }

    /** The response to return and whether it was replayed from an earlier identical request. */
    public record IdempotentResult<T>(T body, int status, boolean replayed) {
    }
}
