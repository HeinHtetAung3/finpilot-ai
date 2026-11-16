package com.finpilot.common.persistence;

import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.persistence.EntityManager;

/**
 * For code that writes with plain SQL ({@code JdbcClient}) inside a JPA transaction: JPA may still hold unwritten
 * changes from earlier in the same transaction (e.g. a workspace created a moment ago), which the SQL's foreign keys
 * and sub-selects need to see. {@link #flush()} writes them first.
 *
 * <p>A direct {@code EntityManager} call bypasses Spring's repository exception translation, so failures are translated
 * with the same Hibernate translator repositories use (a constraint violation becomes a
 * {@code DataIntegrityViolationException} → HTTP 409 instead of a raw Hibernate exception → 500).
 */
@Component
public class PendingChanges {

    private static final HibernateJpaDialect TRANSLATOR = new HibernateJpaDialect();

    private final EntityManager entityManager;

    public PendingChanges(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Writes pending JPA changes; a no-op outside a transaction, where JPA holds no unwritten changes. */
    public void flush() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return;
        }
        try {
            entityManager.flush();
        }
        catch (RuntimeException ex) {
            RuntimeException translated = TRANSLATOR.translateExceptionIfPossible(ex);
            throw translated != null ? translated : ex;
        }
    }
}
