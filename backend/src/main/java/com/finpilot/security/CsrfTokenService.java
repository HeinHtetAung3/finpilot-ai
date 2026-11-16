package com.finpilot.security;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.finpilot.config.DemoProperties;

/**
 * Session-bound CSRF tokens: {@code Base64URL(HMAC-SHA256(secret, sessionTokenHash))}.
 *
 * <p>Nothing extra is stored: the token can be re-derived on every request, works across tabs and reloads,
 * and changes automatically whenever the session token rotates (identity switch, reset).
 * Unlike a plain double-submit cookie it cannot be forged without the server secret.
 */
@Component
public class CsrfTokenService {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public CsrfTokenService(DemoProperties properties) {
        this.key = new SecretKeySpec(properties.csrfSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String tokenFor(byte[] sessionTokenHash) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(sessionTokenHash));
        }
        catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("HMAC-SHA256 not available", ex);
        }
    }

    /** Constant-time comparison so response timing reveals nothing about how much of a guess was right. */
    public boolean matches(String presented, byte[] sessionTokenHash) {
        if (presented == null) {
            return false;
        }
        byte[] expected = tokenFor(sessionTokenHash).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.US_ASCII));
    }
}
