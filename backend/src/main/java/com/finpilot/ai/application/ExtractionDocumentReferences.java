package com.finpilot.ai.application;

import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.finpilot.common.storage.DocumentReferences;

/** The uploaded documents waiting for review, for the orphan sweep. */
@Component
class ExtractionDocumentReferences implements DocumentReferences {

    private final JdbcClient jdbc;

    ExtractionDocumentReferences(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<String> keysInUse() {
        return new HashSet<>(jdbc.sql("SELECT storage_key FROM ai_extraction_documents").query(String.class).list());
    }
}
