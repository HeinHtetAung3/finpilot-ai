package com.finpilot.invoice.application;

import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.finpilot.common.storage.DocumentReferences;

/** The files attached to invoices, for the orphan sweep. */
@Component
class InvoiceDocumentReferences implements DocumentReferences {

    private final JdbcClient jdbc;

    InvoiceDocumentReferences(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<String> keysInUse() {
        return new HashSet<>(jdbc.sql("SELECT storage_key FROM invoice_documents").query(String.class).list());
    }
}
