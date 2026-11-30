package com.finpilot.dashboard.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.Money;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.DemoPrincipal;

/**
 * The personal work queue (docs/api-design.md §3.14): what waits for the identity the visitor is acting as, computed
 * live from the caller's workspace (the workspace condition is in every query). Read-only.
 *
 * <p>Stages come only for the roles the identity holds: the AP clerk's stages for clerks, the approval stage for
 * approvers (only requests this identity may decide: not its own submissions, not assigned to someone else). "Waiting
 * since" is the record's creation for drafts and readings, the submission for approval requests, and the invoice's last
 * change otherwise (invoices keep no time per status). Amounts are per currency, never added across currencies.
 */
@Service
public class WorkQueueService {

    /** Open invoices for due dates: not yet handed over for payment, not rejected. */
    static final String OPEN_INVOICE = "status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED')";
    static final int DUE_SOON_DAYS = 7;

    /**
     * The AP clerk's invoice stages in workflow order, each with its condition on {@code invoices} (unqualified column
     * names). Shared with {@link WorkTaskService}, so the counts and the task list always agree.
     */
    static final Map<String, String> CLERK_INVOICE_STAGES = linked(
            "INVOICES_TO_MATCH", "status = 'DRAFT' AND match_status IN ('NOT_RUN', 'OUTDATED')",
            "INVOICES_BLOCKED", "status = 'DRAFT' AND match_status = 'EXCEPTION'",
            "INVOICES_TO_SUBMIT", "status = 'DRAFT' AND match_status = 'MATCHED'",
            "INVOICES_TO_REVISE", "status = 'REJECTED'",
            "INVOICES_TO_HAND_OVER", "status = 'APPROVED'");

    /** Draft purchase orders waiting to be issued (on {@code purchase_orders po}). */
    static final String PURCHASE_ORDER_TO_ISSUE = "po.status = 'DRAFT'";
    /** Readings waiting for a human check (on {@code ai_extraction_runs}, unqualified). */
    static final String READING_TO_CHECK = "status = 'SUCCEEDED' AND review_status = 'NOT_REVIEWED'";

    private final JdbcClient jdbc;
    private final Clock clock;

    public WorkQueueService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WorkQueue queue(DemoPrincipal principal) {
        UUID w = principal.workspaceId();
        UUID actor = principal.actorId();
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));

        List<Stage> stages = new ArrayList<>();
        if (principal.hasRole(DemoRole.AP_CLERK)) {
            add(stages, purchaseOrdersToIssue(w));
            add(stages, readingsToCheck(w));
            CLERK_INVOICE_STAGES.forEach((key, condition) -> add(stages, invoices(w, key, condition)));
        }
        boolean approver = principal.hasRole(DemoRole.APPROVER);
        if (approver) {
            add(stages, approvals(w, actor, "APPROVALS_TO_DECIDE", Who.DECIDABLE));
        }
        long toDo = stages.stream().mapToLong(Stage::count).sum();

        // Without the approver role every pending request waits on someone else.
        Stage withOthers = approvals(w, actor, "WITH_ANOTHER_PERSON", approver ? Who.NOT_DECIDABLE : Who.ALL);
        Stage overdue = invoices(w, "OVERDUE", OPEN_INVOICE + " AND due_date < :today", today, null);
        Stage dueSoon = invoices(w, "DUE_SOON", OPEN_INVOICE + " AND due_date BETWEEN :today AND :until", today,
                today.plusDays(DUE_SOON_DAYS));
        return new WorkQueue(today, toDo, summary(overdue), summary(dueSoon), summary(withOthers), stages);
    }

    private static void add(List<Stage> stages, Stage stage) {
        if (stage.count() > 0) {
            stages.add(stage);
        }
    }

    private Stage invoices(UUID w, String key, String condition) {
        return invoices(w, key, condition, null, null);
    }

    /** {@code condition} is a constant of this class, never request input. */
    private Stage invoices(UUID w, String key, String condition, LocalDate today, LocalDate until) {
        var sql = jdbc.sql("SELECT currency, count(*) AS n, sum(total_amount) AS amount, min(updated_at) AS since"
                + " FROM invoices WHERE workspace_id = :w AND " + condition + " GROUP BY currency")
                .param("w", w);
        if (today != null) {
            sql = sql.param("today", today);
        }
        if (until != null) {
            sql = sql.param("until", until);
        }
        return stage(key, sql.query((rs, n) -> new Row(rs.getString("currency"), rs.getLong("n"),
                rs.getBigDecimal("amount"), rs.getObject("since", OffsetDateTime.class))).list());
    }

    private Stage purchaseOrdersToIssue(UUID w) {
        List<Row> rows = jdbc.sql("""
                SELECT po.currency, count(DISTINCT po.id) AS n, sum(round(li.quantity * li.unit_price, 2)) AS amount,
                       min(po.created_at) AS since
                  FROM purchase_orders po
                  JOIN purchase_order_items li ON li.workspace_id = po.workspace_id AND li.purchase_order_id = po.id
                 WHERE po.workspace_id = :w AND\s""" + PURCHASE_ORDER_TO_ISSUE + """

                 GROUP BY po.currency""")
                .param("w", w)
                .query((rs, n) -> new Row(rs.getString("currency"), rs.getLong("n"), rs.getBigDecimal("amount"),
                        rs.getObject("since", OffsetDateTime.class)))
                .list();
        return stage("PURCHASE_ORDERS_TO_ISSUE", rows);
    }

    private Stage readingsToCheck(UUID w) {
        List<Row> rows = jdbc.sql("""
                SELECT count(*) AS n, min(created_at) AS since
                  FROM ai_extraction_runs
                 WHERE workspace_id = :w AND\s""" + READING_TO_CHECK + """

                HAVING count(*) > 0""")
                .param("w", w)
                .query((rs, n) -> new Row(null, rs.getLong("n"), null, rs.getObject("since", OffsetDateTime.class)))
                .list();
        return stage("READINGS_TO_CHECK", rows);
    }

    enum Who {
        DECIDABLE, NOT_DECIDABLE, ALL
    }

    /**
     * Which pending approval requests (on {@code approval_requests a}, parameter {@code :actor}). DECIDABLE: those an
     * approver identity may decide (not submitted by it, unassigned or assigned to it); NOT_DECIDABLE: the rest; ALL:
     * every one (for identities without the approver role).
     */
    static String approvalFilter(Who who) {
        String mine = "(a.submitted_by_actor_id <> :actor"
                + " AND (a.assigned_approver_actor_id IS NULL OR a.assigned_approver_actor_id = :actor))";
        return switch (who) {
            case DECIDABLE -> mine;
            case NOT_DECIDABLE -> "NOT " + mine;
            case ALL -> "(:actor IS NOT NULL)";
        };
    }

    private static Map<String, String> linked(String... keysAndValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }

    private Stage approvals(UUID w, UUID actor, String key, Who who) {
        String filter = approvalFilter(who);
        List<Row> rows = jdbc.sql("SELECT i.currency, count(*) AS n, sum(i.total_amount) AS amount,"
                + " min(a.submitted_at) AS since"
                + " FROM approval_requests a JOIN invoices i ON i.workspace_id = a.workspace_id AND i.id = a.invoice_id"
                + " WHERE a.workspace_id = :w AND a.status = 'PENDING' AND " + filter
                + " GROUP BY i.currency")
                .param("w", w).param("actor", actor)
                .query((rs, n) -> new Row(rs.getString("currency"), rs.getLong("n"), rs.getBigDecimal("amount"),
                        rs.getObject("since", OffsetDateTime.class)))
                .list();
        return stage(key, rows);
    }

    private static Stage stage(String key, List<Row> rows) {
        long count = 0;
        Instant since = null;
        Map<String, BigDecimal> totals = new TreeMap<>();
        for (Row row : rows) {
            count += row.count();
            if (row.since() != null) {
                Instant at = row.since().toInstant();
                since = since == null || at.isBefore(since) ? at : since;
            }
            if (row.currency() != null && row.amount() != null) {
                totals.merge(row.currency(), row.amount(), BigDecimal::add);
            }
        }
        List<CurrencyAmount> amounts = totals.entrySet().stream()
                .map(e -> new CurrencyAmount(e.getKey(), Money.formatAmount(e.getValue()))).toList();
        return new Stage(key, count, since, amounts);
    }

    private static Summary summary(Stage stage) {
        return new Summary(stage.count(), stage.since(), stage.totalsByCurrency());
    }

    private record Row(String currency, long count, BigDecimal amount, OffsetDateTime since) {
    }

    public record CurrencyAmount(String currency, String amount) {
    }

    /** One kind of work: how many, waiting since when, and their totals per currency (empty when not money). */
    public record Stage(String key, long count, Instant since, List<CurrencyAmount> totalsByCurrency) {
    }

    public record Summary(long count, Instant since, List<CurrencyAmount> totalsByCurrency) {
    }

    /**
     * {@code toDo}: everything in {@code stages}. {@code overdue}/{@code dueSoon}: open invoices by due date (today and
     * the next {@value #DUE_SOON_DAYS} days). {@code withAnotherPerson}: pending approval requests this identity cannot
     * decide.
     */
    public record WorkQueue(LocalDate today, long toDo, Summary overdue, Summary dueSoon, Summary withAnotherPerson,
            List<Stage> stages) {
    }
}
