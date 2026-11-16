package com.finpilot.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Test-only lookups that mirror what the server does with a session token. */
public final class TestSessions {

    private TestSessions() {
    }

    public static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static UUID workspaceOf(JdbcTemplate jdbc, String token) {
        return jdbc.queryForObject("SELECT workspace_id FROM demo_sessions WHERE token_hash = ?", UUID.class,
                hash(token));
    }
}
