package com.finpilot.supplier.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.supplier.domain.SupplierStatus;

/**
 * Workspace-owned repository: every lookup takes the server-resolved workspace id (enforced by
 * {@code WorkspaceIsolationArchitectureTest}). There is deliberately no delete method (WF-02).
 */
public interface SupplierRepository extends Repository<SupplierEntity, UUID> {

    SupplierEntity save(SupplierEntity supplier);

    /** Flushes immediately so constraint violations and the incremented version are known before responding. */
    SupplierEntity saveAndFlush(SupplierEntity supplier);

    Optional<SupplierEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);

    boolean existsByWorkspaceIdAndNameIgnoreCase(UUID workspaceId, String name);

    boolean existsByWorkspaceIdAndSupplierCode(UUID workspaceId, String supplierCode);

    List<SupplierEntity> findByWorkspaceIdAndIdIn(UUID workspaceId, Collection<UUID> ids);

    /**
     * Filtered list. {@code pattern} is a lower-case LIKE pattern with {@code !} as the escape character (user input
     * is escaped, so {@code %} and {@code _} typed by a visitor match literally); pass {@code "%"} for "any".
     * No nullable parameters: avoids PostgreSQL "could not determine data type" issues with {@code :x IS NULL}.
     */
    @Query("""
            SELECT s FROM SupplierEntity s
             WHERE s.workspaceId = :workspaceId
               AND s.status IN :statuses
               AND s.defaultCurrency IN :currencies
               AND (LOWER(s.name) LIKE :pattern ESCAPE '!' OR LOWER(s.supplierCode) LIKE :pattern ESCAPE '!')
            """)
    Page<SupplierEntity> findByWorkspaceIdFiltered(@Param("workspaceId") UUID workspaceId,
            @Param("statuses") Collection<SupplierStatus> statuses,
            @Param("currencies") Collection<CurrencyCode> currencies, @Param("pattern") String pattern,
            Pageable pageable);
}
