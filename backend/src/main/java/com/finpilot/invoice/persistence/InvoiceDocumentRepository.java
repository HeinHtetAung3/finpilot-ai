package com.finpilot.invoice.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface InvoiceDocumentRepository extends Repository<InvoiceDocumentEntity, UUID> {

    InvoiceDocumentEntity saveAndFlush(InvoiceDocumentEntity document);

    List<InvoiceDocumentEntity> findByWorkspaceIdAndInvoiceIdOrderByUploadedAtAsc(UUID workspaceId, UUID invoiceId);

    Optional<InvoiceDocumentEntity> findByWorkspaceIdAndInvoiceIdAndId(UUID workspaceId, UUID invoiceId, UUID id);

    long countByWorkspaceIdAndInvoiceId(UUID workspaceId, UUID invoiceId);

    long deleteByWorkspaceIdAndInvoiceIdAndId(UUID workspaceId, UUID invoiceId, UUID id);

    long deleteByWorkspaceIdAndInvoiceId(UUID workspaceId, UUID invoiceId);
}
