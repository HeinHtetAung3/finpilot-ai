package com.finpilot.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Creates and hashes opaque demo session tokens.
 *
 * <ul>
 *   <li>Token: 32 bytes from {@link SecureRandom}, Base64URL without padding → 43 characters, 256 bits of entropy.</li>
 *   <li>Stored form: SHA-256 of the token. A fast hash is appropriate because the input is high-entropy random
 *       data; slow password hashes (bcrypt, Argon2) exist to protect <em>low-entropy</em> human passwords.</li>
 * </ul>
 */
@Component
public class SessionTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final SecureRandom random = new SecureRandom();

    public IssuedToken issue() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedToken(token, hash(token));
    }

    /** Cheap shape check so garbage cookies are rejected without a database round trip. */
    public boolean isWellFormed(String token) {
        return token != null && TOKEN_FORMAT.matcher(token).matches();
    }

    public byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    /** A freshly issued token (sent once in Set-Cookie) and its hash (stored). */
    public record IssuedToken(String token, byte[] hash) {

        @Override
        public String toString() {
            return "IssuedToken[****]";
        }
    }
}
