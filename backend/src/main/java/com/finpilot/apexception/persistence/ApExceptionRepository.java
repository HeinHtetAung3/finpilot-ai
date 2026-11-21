package com.finpilot.apexception.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface ApExceptionRepository extends Repository<ApExceptionEntity, UUID> {

    ApExceptionEntity save(ApExceptionEntity exception);

    Optional<ApExceptionEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    List<ApExceptionEntity> findByWorkspaceIdAndInvoiceIdAndStatus(UUID workspaceId, UUID invoiceId, String status);

    /** Work queue; optional filters are passed as "any" sets. */
    @Query("""
            SELECT e FROM ApExceptionEntity e
             WHERE e.workspaceId = :workspaceId AND e.status IN :statuses AND e.code IN :codes
            """)
    Page<ApExceptionEntity> findByWorkspaceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("statuses") Collection<String> statuses, @Param("codes") Collection<String> codes,
            Pageable pageable);

    @Query("""
            SELECT e FROM ApExceptionEntity e
             WHERE e.workspaceId = :workspaceId AND e.invoiceId = :invoiceId
               AND e.status IN :statuses AND e.code IN :codes
            """)
    Page<ApExceptionEntity> findByWorkspaceIdAndInvoiceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("invoiceId") UUID invoiceId, @Param("statuses") Collection<String> statuses,
            @Param("codes") Collection<String> codes, Pageable pageable);
}
