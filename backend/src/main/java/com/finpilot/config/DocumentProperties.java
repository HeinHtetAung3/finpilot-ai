package com.finpilot.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Invoice document settings ({@code finpilot.documents.*}), docs/security-design.md §10 and BD-11.
 *
 * @param localRoot      directory for the local-disk {@code DocumentStorage}; outside the web root and git-ignored
 *                       (relative paths resolve against the backend's working directory)
 * @param maxBytes       largest accepted file (also enforced by {@code spring.servlet.multipart.max-file-size})
 * @param maxPerInvoice  documents per invoice
 */
@ConfigurationProperties("finpilot.documents")
public record DocumentProperties(
        @DefaultValue("var/documents") Path localRoot,
        @DefaultValue("5242880") long maxBytes,
        @DefaultValue("3") int maxPerInvoice) {

    public DocumentProperties {
        if (maxBytes < 1 || maxBytes > 5_242_880) {
            throw new IllegalStateException("finpilot.documents.max-bytes must be 1..5242880 (ck_invoice_documents_size)");
        }
        if (maxPerInvoice < 1) {
            throw new IllegalStateException("finpilot.documents.max-per-invoice must be at least 1");
        }
    }
}
