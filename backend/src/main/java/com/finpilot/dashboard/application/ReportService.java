package com.finpilot.dashboard.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.Money;
import com.finpilot.security.DemoPrincipal;

/**
 * Reports & analytics (docs/api-design.md §3.13, ui-design §12.6 D2): figures about the invoices whose invoice date
 * falls in a period, computed live with aggregate SQL from the caller's workspace (the workspace condition is in every
 * query). Read-only and never exported. Amounts are summed per currency in PostgreSQL {@code numeric} and returned as
 * fixed-scale strings; amounts in different currencies are never added together. Statuses are the invoices' current
 * ones.
 */
@Service
public class ReportService {

    /** Rows of the supplier table. */
    static final int TOP_SUPPLIERS = 10;

    private final JdbcClient jdbc;
    private final Clock clock;

    public ReportService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Report report(DemoPrincipal principal, LocalDate from, LocalDate to) {
        UUID w = principal.workspaceId();
        InvoicePeriod period = InvoicePeriod.resolve(from, to, clock);

        List<CurrencyTotal> totals = jdbc.sql("""
                SELECT currency, count(*) AS invoices, sum(total_amount) AS amount
                  FROM invoices
                 WHERE workspace_id = :w AND invoice_date BETWEEN :from AND :to
                 GROUP BY currency
                 ORDER BY currency""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .query((rs, n) -> new CurrencyTotal(rs.getString("currency"), rs.getLong("invoices"),
                        Money.formatAmount(rs.getBigDecimal("amount"))))
                .list();

        StatusSplit status = jdbc.sql("""
                SELECT count(*) FILTER (WHERE status = 'DRAFT') AS draft,
                       count(*) FILTER (WHERE status = 'PENDING_APPROVAL') AS pending,
                       count(*) FILTER (WHERE status = 'APPROVED') AS approved,
                       count(*) FILTER (WHERE status = 'REJECTED') AS rejected,
                       count(*) FILTER (WHERE status = 'PAYMENT_READY') AS ready
                  FROM invoices
                 WHERE workspace_id = :w AND invoice_date BETWEEN :from AND :to""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .query((rs, n) -> new StatusSplit(rs.getLong("draft"), rs.getLong("pending"),
                        rs.getLong("approved"), rs.getLong("rejected"), rs.getLong("ready")))
                .single();

        MatchingSplit matching = jdbc.sql("""
                SELECT count(*) FILTER (WHERE match_status = 'MATCHED') AS matched,
                       count(*) FILTER (WHERE match_status = 'EXCEPTION') AS exception,
                       count(*) FILTER (WHERE match_status IN ('NOT_RUN', 'OUTDATED')) AS not_matched
                  FROM invoices
                 WHERE workspace_id = :w AND invoice_date BETWEEN :from AND :to""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .query((rs, n) -> new MatchingSplit(rs.getLong("matched"), rs.getLong("exception"),
                        rs.getLong("not_matched")))
                .single();

        List<ReasonCount> exceptions = jdbc.sql("""
                SELECT e.code, count(*) AS raised, count(*) FILTER (WHERE e.status = 'OPEN') AS still_open
                  FROM ap_exceptions e
                  JOIN invoices i ON i.workspace_id = e.workspace_id AND i.id = e.invoice_id
                 WHERE e.workspace_id = :w AND i.invoice_date BETWEEN :from AND :to
                 GROUP BY e.code
                 ORDER BY raised DESC, e.code""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .query((rs, n) -> new ReasonCount(rs.getString("code"), rs.getLong("raised"),
                        rs.getLong("still_open")))
                .list();

        List<SupplierTotal> suppliers = jdbc.sql("""
                SELECT s.id, s.supplier_code, s.name, i.currency, count(*) AS invoices,
                       sum(i.total_amount) AS amount
                  FROM invoices i
                  JOIN suppliers s ON s.workspace_id = i.workspace_id AND s.id = i.supplier_id
                 WHERE i.workspace_id = :w AND i.invoice_date BETWEEN :from AND :to AND i.status <> 'REJECTED'
                 GROUP BY s.id, s.supplier_code, s.name, i.currency
                 ORDER BY i.currency, amount DESC, s.name
                 LIMIT :limit""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .param("limit", TOP_SUPPLIERS)
                .query((rs, n) -> new SupplierTotal(rs.getObject("id", UUID.class), rs.getString("supplier_code"),
                        rs.getString("name"), rs.getString("currency"), rs.getLong("invoices"),
                        Money.formatAmount(rs.getBigDecimal("amount"))))
                .list();

        ApprovalTimes approvals = jdbc.sql("""
                SELECT count(*) FILTER (WHERE a.status <> 'PENDING') AS decided,
                       count(*) FILTER (WHERE a.status = 'PENDING') AS pending,
                       CAST(round(avg(extract(epoch FROM a.decided_at - a.submitted_at) / 60)
                             FILTER (WHERE a.status <> 'PENDING')) AS bigint) AS avg_minutes,
                       CAST(round(max(extract(epoch FROM a.decided_at - a.submitted_at) / 60)
                             FILTER (WHERE a.status <> 'PENDING')) AS bigint) AS max_minutes
                  FROM approval_requests a
                  JOIN invoices i ON i.workspace_id = a.workspace_id AND i.id = a.invoice_id
                 WHERE a.workspace_id = :w AND i.invoice_date BETWEEN :from AND :to""")
                .param("w", w).param("from", period.from()).param("to", period.to())
                .query((rs, n) -> new ApprovalTimes(rs.getLong("decided"), rs.getLong("pending"),
                        rs.getObject("avg_minutes", Long.class), rs.getObject("max_minutes", Long.class)))
                .single();

        return new Report(period.from(), period.to(), totals, status, matching, exceptions, suppliers, approvals);
    }

    /** Invoices of one currency dated in the period, any status. */
    public record CurrencyTotal(String currency, long invoices, String totalAmount) {
    }

    public record StatusSplit(long draft, long pendingApproval, long approved, long rejected, long paymentReady) {
    }

    /** {@code notMatched}: never run, or outdated by a later change. */
    public record MatchingSplit(long matched, long exception, long notMatched) {
    }

    /** Exceptions of the period's invoices by reason: how many were raised and how many are still open. */
    public record ReasonCount(String code, long raised, long open) {
    }

    /** Amount invoiced by a supplier in one currency (rejected invoices left out). */
    public record SupplierTotal(UUID supplierId, String supplierCode, String supplierName, String currency,
            long invoices, String totalAmount) {
    }

    /** Submission to decision, in whole minutes; null when nothing was decided. */
    public record ApprovalTimes(long decided, long pending, Long averageMinutes, Long longestMinutes) {
    }

    public record Report(LocalDate from, LocalDate to, List<CurrencyTotal> totalsByCurrency, StatusSplit status,
            MatchingSplit matching, List<ReasonCount> exceptionsByReason, List<SupplierTotal> suppliers,
            ApprovalTimes approvals) {
    }
}
