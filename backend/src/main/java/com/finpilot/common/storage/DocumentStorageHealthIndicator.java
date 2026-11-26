package com.finpilot.common.storage;

import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

import com.finpilot.config.DocumentProperties;

/**
 * {@code documentStorage} in {@code /actuator/health} and the readiness probe (observability, Phase 10): DOWN when the
 * document folder cannot be written, so a deployment stops sending traffic instead of failing every upload. Writes and
 * deletes one small probe file; no path or detail is shown publicly ({@code show-details: never}).
 */
@Component("documentStorage")
public class DocumentStorageHealthIndicator extends AbstractHealthIndicator {

    private final Path root;

    public DocumentStorageHealthIndicator(DocumentProperties properties) {
        super("Document storage check failed");
        this.root = properties.localRoot().toAbsolutePath().normalize();
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        if (!Files.isDirectory(root)) {
            builder.down();
            return;
        }
        Path probe = Files.createTempFile(root, ".health-", ".tmp");
        Files.delete(probe);
        builder.up();
    }
}
