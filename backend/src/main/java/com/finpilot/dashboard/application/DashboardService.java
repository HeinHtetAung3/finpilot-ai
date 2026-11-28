package com.finpilot.dashboard.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.audit.application.AuditTrail;
import com.finpilot.common.money.Money;
import com.finpilot.common.web.ApiException;
import com.finpilot.security.DemoPrincipal;

/**
 * The dashboard (docs/api-design.md §3.2, BR-12): counts and totals computed live from the caller's workspace on every
 * request, never cached or stored. A read model across modules, kept to plain aggregate SQL in which the workspace
 * condition is always present; it changes nothing.
 *
 * <p>Amounts are summed per currency in PostgreSQL {@code numeric} and returned as fixed-scale strings; amounts in
 * different currencies are never added together.
 *
 * <p>Status counts and the approval/payment totals are always "as of now". Only the period figures and the weekly
 * volume follow the requested period, by invoice date (ui-design §12.6 D3).
 */
@Service
public class DashboardService {

    static final int RECENT_ACTIVITY = 8;
    static final int VOLUME_WEEKS = 8;
    /** Longest period a caller may ask for, so the weekly series stays small. */
    static final int MAX_PERIOD_DAYS = 366;

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public DashboardService(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /** The default period: the last {@value #VOLUME_WEEKS} Monday-to-Sunday weeks, up to today. */
    @Transactional(readOnly = true)
    public Summary summary(DemoPrincipal principal) {
        return summary(principal, null, null);
    }

    /**
     * @param from first invoice date of the period (inclusive); defaults to the Monday {@value #VOLUME_WEEKS} weeks
     *        back from {@code to}
     * @param to last invoice date of the period (inclusive); defaults to today (UTC)
     */
    @Transactional(readOnly = true)
    public Summary summary(DemoPrincipal principal, LocalDate from, LocalDate to) {
        UUID workspace = principal.workspaceId();
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from
                : end.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(VOLUME_WEEKS - 1);
        if (start.isAfter(end)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "from must not be after to.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_PERIOD_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD",
                    "The period may be at most " + MAX_PERIOD_DAYS + " days.");
        }
        Map<String, Long> invoices = counts("SELECT status, count(*) FROM invoices WHERE workspace_id = :w"
                + " GROUP BY status", workspace);
        Map<String, Long> orders = counts("SELECT status, count(*) FROM purchase_orders WHERE workspace_id = :w"
                + " GROUP BY status", workspace);
        long openExceptions = jdbc.sql("SELECT count(*) FROM ap_exceptions WHERE workspace_id = :w AND status = 'OPEN'")
                .param("w", workspace).query(Long.class).single();
        List<CurrencyTotals> totals = jdbc.sql("""
                SELECT currency,
                       COALESCE(sum(total_amount) FILTER (WHERE status = 'PENDING_APPROVAL'), 0) AS pending,
                       COALESCE(sum(total_amount) FILTER (WHERE status = 'PAYMENT_READY'), 0) AS ready
                  FROM invoices
                 WHERE workspace_id = :w AND status IN ('PENDING_APPROVAL', 'PAYMENT_READY')
                 GROUP BY currency
                 ORDER BY currency""")
                .param("w", workspace)
                .query((rs, n) -> new CurrencyTotals(rs.getString("currency"),
                        Money.formatAmount(rs.getBigDecimal("pending")), Money.formatAmount(rs.getBigDecimal("ready"))))
                .list();
        List<Activity> recent = audit.search(workspace, new AuditTrail.Filter(null, null, null, null, null, null),
                PageRequest.of(0, RECENT_ACTIVITY)).getContent().stream()
                .map(e -> new Activity(e.entry().occurredAt(), e.entry().action(), e.entry().actorDisplayName(),
                        e.entry().summary(), e.entityType(),
                        // Workspace and session ids are never part of a response (as in the audit API).
                        e.entityType().startsWith("DEMO_") ? null : e.entityId(), e.entityLabel()))
                .toList();
        // Invoices dated in the period, per week (weeks start on Monday; weeks without invoices count 0). The first
        // and last week count only the days inside the period.
        List<WeekCount> volume = jdbc.sql("""
                SELECT w::date AS week_start, count(i.id) AS invoices
                  FROM generate_series(date_trunc('week', CAST(:from AS date)),
                                       date_trunc('week', CAST(:to AS date)), interval '1 week') AS w
                  LEFT JOIN invoices i
                         ON i.workspace_id = :w AND date_trunc('week', i.invoice_date) = w
                        AND i.invoice_date BETWEEN :from AND :to
                 GROUP BY w
                 ORDER BY w""")
                .param("from", start).param("to", end).param("w", workspace)
                .query((rs, n) -> new WeekCount(rs.getObject("week_start", LocalDate.class), rs.getLong("invoices")))
                .list();
        List<CurrencyAmount> invoiced = jdbc.sql("""
                SELECT currency, sum(total_amount) AS amount
                  FROM invoices
                 WHERE workspace_id = :w AND invoice_date BETWEEN :from AND :to
                 GROUP BY currency
                 ORDER BY currency""")
                .param("w", workspace).param("from", start).param("to", end)
                .query((rs, n) -> new CurrencyAmount(rs.getString("currency"),
                        Money.formatAmount(rs.getBigDecimal("amount"))))
                .list();
        long invoiceCount = volume.stream().mapToLong(WeekCount::invoices).sum();
        return new Summary(
                new InvoiceCounts(get(invoices, "DRAFT"), get(invoices, "PENDING_APPROVAL"), get(invoices, "APPROVED"),
                        get(invoices, "REJECTED"), get(invoices, "PAYMENT_READY")),
                openExceptions,
                new OrderCounts(get(orders, "DRAFT"), get(orders, "ISSUED") + get(orders, "PARTIALLY_RECEIVED"),
                        get(orders, "RECEIVED")),
                totals, new Period(start, end, invoiceCount, invoiced), volume, recent);
    }

    private Map<String, Long> counts(String sql, UUID workspace) {
        Map<String, Long> counts = new TreeMap<>();
        jdbc.sql(sql).param("w", workspace).query((rs, n) -> counts.put(rs.getString(1), rs.getLong(2))).list();
        return counts;
    }

    private static long get(Map<String, Long> counts, String status) {
        return counts.getOrDefault(status, 0L);
    }

    public record InvoiceCounts(long draft, long pendingApproval, long approved, long rejected, long paymentReady) {
    }

    /** {@code open}: issued or partially received, i.e. still expecting goods. */
    public record OrderCounts(long draft, long open, long received) {
    }

    /** Fixed-scale amounts ("1250.00") of one currency. */
    public record CurrencyTotals(String currency, String pendingApprovalAmount, String paymentReadyAmount) {
    }

    /** A fixed-scale amount ("1250.00") in one currency. */
    public record CurrencyAmount(String currency, String amount) {
    }

    /**
     * Invoices whose invoice date falls in {@code from}..{@code to} (inclusive), whatever their status: how many and
     * their totals per currency.
     */
    public record Period(LocalDate from, LocalDate to, long invoiceCount, List<CurrencyAmount> totalsByCurrency) {
    }

    /** Invoices whose invoice date falls in the week starting on {@code weekStart} (a Monday). */
    public record WeekCount(LocalDate weekStart, long invoices) {
    }

    /** {@code entityId} is null for session and workspace events. */
    public record Activity(Instant occurredAt, String action, String actorDisplayName, String summary,
            String entityType, UUID entityId, String entityLabel) {
    }

    public record Summary(InvoiceCounts invoices, long openExceptions, OrderCounts purchaseOrders,
            List<CurrencyTotals> totalsByCurrency, Period period, List<WeekCount> invoiceVolume, List<Activity> recentActivity) {
    }
}
