package com.finpilot.matching.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Workspace-owned repository (scoped access only; checked by {@code WorkspaceIsolationArchitectureTest}). */
public interface MatchingRunRepository extends Repository<MatchingRunEntity, UUID> {

    MatchingRunEntity saveAndFlush(MatchingRunEntity run);

    Optional<MatchingRunEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    Page<MatchingRunEntity> findByWorkspaceIdAndInvoiceIdOrderByRunNumberDesc(UUID workspaceId, UUID invoiceId,
            Pageable pageable);

    /** Highest run number of an invoice (0 if never matched); read under the invoice row lock. */
    @Query("""
            SELECT COALESCE(MAX(r.runNumber), 0) FROM MatchingRunEntity r
             WHERE r.workspaceId = :workspaceId AND r.invoiceId = :invoiceId
            """)
    int findMaxRunNumberByWorkspaceIdAndInvoiceId(@Param("workspaceId") UUID workspaceId,
            @Param("invoiceId") UUID invoiceId);
}
