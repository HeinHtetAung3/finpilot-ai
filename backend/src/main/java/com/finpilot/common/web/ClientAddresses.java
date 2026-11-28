package com.finpilot.common.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The visitor's address for per-address limits (demo starts per hour, security-design §8).
 *
 * <p>Locally the socket address is the visitor. Behind a hosting proxy it is the proxy, the same for everyone, so the
 * address must come from {@code X-Forwarded-For}. That header is an ordinary request header: a visitor can send one,
 * and proxies append to it. So it is read <em>from the right</em>: with {@code trusted-proxies} = N, the entry N
 * places from the right is the address the first trusted proxy saw; anything a visitor wrote further left is ignored.
 * If the header has fewer entries than expected, the socket address is used (it never guesses).
 *
 * <p>Spring's generic forwarded-header support is deliberately not used: it takes the leftmost entry, which a
 * visitor controls.
 */
@Component
public class ClientAddresses {

    static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final int MAX_LENGTH = 64;

    private final boolean forwarded;
    private final int trustedProxies;

    public ClientAddresses(@Value("${finpilot.client-ip.source:remote-address}") String source,
            @Value("${finpilot.client-ip.trusted-proxies:1}") int trustedProxies) {
        if (!source.equals("remote-address") && !source.equals("forwarded-for")) {
            throw new IllegalStateException("finpilot.client-ip.source must be remote-address or forwarded-for");
        }
        if (trustedProxies < 1) {
            throw new IllegalStateException("finpilot.client-ip.trusted-proxies must be at least 1");
        }
        this.forwarded = source.equals("forwarded-for");
        this.trustedProxies = trustedProxies;
    }

    public String of(HttpServletRequest request) {
        if (!forwarded) {
            return request.getRemoteAddr();
        }
        List<String> entries = new ArrayList<>();
        for (String header : Collections.list(request.getHeaders(FORWARDED_FOR))) {
            for (String part : header.split(",")) {
                String entry = part.trim();
                if (!entry.isEmpty()) {
                    entries.add(entry);
                }
            }
        }
        int index = entries.size() - trustedProxies;
        if (index < 0) {
            return request.getRemoteAddr();
        }
        String address = entries.get(index);
        return address.length() > MAX_LENGTH ? address.substring(0, MAX_LENGTH) : address;
    }
}
