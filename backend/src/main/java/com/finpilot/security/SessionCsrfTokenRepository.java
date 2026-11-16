package com.finpilot.security;

import java.util.UUID;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Plugs the session-bound HMAC CSRF token into Spring Security's standard {@code CsrfFilter}.
 *
 * <p>The expected token is derived from the session cookie: {@code HMAC(secret, SHA-256(cookie))}. Nothing is
 * stored. Without a session cookie there is no valid token, so every protected request is rejected (403). Whether
 * the session itself is still valid is checked separately by the authentication filter (401).
 */
public class SessionCsrfTokenRepository implements CsrfTokenRepository {

    public static final String HEADER_NAME = "X-CSRF-Token";
    private static final String PARAMETER_NAME = "_csrf";

    private final SessionCookieService cookies;
    private final SessionTokenService tokens;
    private final CsrfTokenService csrfTokens;

    public SessionCsrfTokenRepository(SessionCookieService cookies, SessionTokenService tokens,
            CsrfTokenService csrfTokens) {
        this.cookies = cookies;
        this.tokens = tokens;
        this.csrfTokens = csrfTokens;
    }

    @Override
    public CsrfToken loadToken(HttpServletRequest request) {
        return cookies.readToken(request)
                .filter(tokens::isWellFormed)
                .map(raw -> (CsrfToken) new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME,
                        csrfTokens.tokenFor(tokens.hash(raw))))
                .orElse(null);
    }

    /** Only reached when there is no session cookie: a random value that no client can know, so checks fail. */
    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        return new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, "no-session-" + UUID.randomUUID());
    }

    /** Nothing to persist: tokens are derived, and they are handed to the SPA in JSON response bodies. */
    @Override
    public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        // intentionally empty
    }
}
