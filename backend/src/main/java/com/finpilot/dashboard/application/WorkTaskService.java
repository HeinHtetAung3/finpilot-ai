package com.finpilot.dashboard.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.money.Money;
import com.finpilot.dashboard.application.WorkQueueService.CurrencyAmount;
import com.finpilot.dashboard.application.WorkQueueService.Who;
import com.finpilot.demo.domain.DemoRole;
import com.finpilot.security.DemoPrincipal;

/**
 * The task list (docs/api-design.md §3.14): the records behind each stage of the work queue, one row per record, for
 * the identity the visitor is acting as. Same conditions as {@link WorkQueueService} (shared constants), the caller's
 * workspace in every query and every join. Read-only.
 *
 * <p>At most {@value #LIMIT_PER_KIND} rows per kind, oldest first; {@code truncated} says when a kind had more.
 */
@Service
public class WorkTaskService {

    static final int LIMIT_PER_KIND = 200;

    private final JdbcClient jdbc;
    private final Clock clock;

    public WorkTaskService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public TaskList tasks(DemoPrincipal principal) {
        UUID w = principal.workspaceId();
        List<List<Task>> kinds = new ArrayList<>();
        if (principal.hasRole(DemoRole.AP_CLERK)) {
            kinds.add(purchaseOrdersToIssue(w));
            kinds.add(readingsToCheck(w));
            WorkQueueService.CLERK_INVOICE_STAGES.forEach((key, condition) -> kinds.add(invoices(w, key, condition)));
        }
        if (principal.hasRole(DemoRole.APPROVER)) {
            kinds.add(approvalsToDecide(w, principal.actorId()));
        }
        boolean truncated = kinds.stream().anyMatch(k -> k.size() > LIMIT_PER_KIND);
        List<Task> tasks = kinds.stream()
                .flatMap(k -> k.stream().limit(LIMIT_PER_KIND))
                .sorted(Comparator.comparing(Task::since, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Task::reference))
                .toList();
        return new TaskList(LocalDate.now(clock.withZone(ZoneOffset.UTC)), tasks, truncated);
    }

    /** One more than the limit, so a full kind can be told apart from a truncated one. */
    private static final String LIMIT = " LIMIT " + (LIMIT_PER_KIND + 1);

    private List<Task> purchaseOrdersToIssue(UUID w) {
        return jdbc.sql("""
                SELECT po.id, po.po_number AS reference, s.name AS supplier, po.currency,
                       sum(round(li.quantity * li.unit_price, 2)) AS amount, po.created_at AS since
                  FROM purchase_orders po
                  JOIN suppliers s ON s.workspace_id = po.workspace_id AND s.id = po.supplier_id
                  JOIN purchase_order_items li ON li.workspace_id = po.workspace_id AND li.purchase_order_id = po.id
                 WHERE po.workspace_id = :w AND\s""" + WorkQueueService.PURCHASE_ORDER_TO_ISSUE + """

                 GROUP BY po.id, po.po_number, s.name, po.currency, po.created_at
                 ORDER BY po.created_at, po.po_number""" + LIMIT)
                .param("w", w)
                .query((rs, n) -> task("PURCHASE_ORDERS_TO_ISSUE", rs.getObject("id", UUID.class),
                        rs.getString("reference"), rs.getString("supplier"), null, rs.getString("currency"),
                        rs.getBigDecimal("amount"), rs.getObject("since", OffsetDateTime.class)))
                .list();
    }

    private List<Task> readingsToCheck(UUID w) {
        return jdbc.sql("""
                SELECT r.id, d.original_filename AS reference, r.created_at AS since
                  FROM (SELECT * FROM ai_extraction_runs WHERE workspace_id = :w AND\s"""
                + WorkQueueService.READING_TO_CHECK + """
                ) r
                  JOIN ai_extraction_documents d ON d.workspace_id = r.workspace_id AND d.id = r.extraction_document_id
                 ORDER BY r.created_at, d.original_filename""" + LIMIT)
                .param("w", w)
                .query((rs, n) -> task("READINGS_TO_CHECK", rs.getObject("id", UUID.class),
                        rs.getString("reference"), null, null, null, null,
                        rs.getObject("since", OffsetDateTime.class)))
                .list();
    }

    /** {@code condition} is a constant of {@link WorkQueueService}, never request input. */
    private List<Task> invoices(UUID w, String key, String condition) {
        return jdbc.sql("""
                SELECT i.id, i.reference, s.name AS supplier, i.due_date, i.currency, i.total_amount AS amount,
                       i.updated_at AS since
                  FROM (SELECT * FROM invoices WHERE workspace_id = :w AND\s""" + condition + """
                ) i
                  JOIN suppliers s ON s.workspace_id = i.workspace_id AND s.id = i.supplier_id
                 ORDER BY i.updated_at, i.reference""" + LIMIT)
                .param("w", w)
                .query((rs, n) -> task(key, rs.getObject("id", UUID.class), rs.getString("reference"),
                        rs.getString("supplier"), rs.getObject("due_date", LocalDate.class),
                        rs.getString("currency"), rs.getBigDecimal("amount"),
                        rs.getObject("since", OffsetDateTime.class)))
                .list();
    }

    /** The approval requests this identity may decide; the row links to the request, named by its invoice. */
    private List<Task> approvalsToDecide(UUID w, UUID actor) {
        return jdbc.sql("""
                SELECT a.id, i.reference, s.name AS supplier, i.due_date, i.currency, i.total_amount AS amount,
                       a.submitted_at AS since
                  FROM approval_requests a
                  JOIN invoices i ON i.workspace_id = a.workspace_id AND i.id = a.invoice_id
                  JOIN suppliers s ON s.workspace_id = i.workspace_id AND s.id = i.supplier_id
                 WHERE a.workspace_id = :w AND a.status = 'PENDING' AND\s"""
                + WorkQueueService.approvalFilter(Who.DECIDABLE) + """

                 ORDER BY a.submitted_at, i.reference""" + LIMIT)
                .param("w", w).param("actor", actor)
                .query((rs, n) -> task("APPROVALS_TO_DECIDE", rs.getObject("id", UUID.class),
                        rs.getString("reference"), rs.getString("supplier"),
                        rs.getObject("due_date", LocalDate.class), rs.getString("currency"),
                        rs.getBigDecimal("amount"), rs.getObject("since", OffsetDateTime.class)))
                .list();
    }

    private static Task task(String kind, UUID id, String reference, String supplier, LocalDate dueDate,
            String currency, BigDecimal amount, OffsetDateTime since) {
        CurrencyAmount money = currency == null || amount == null ? null
                : new CurrencyAmount(currency, Money.formatAmount(amount));
        return new Task(kind, id, reference, supplier, dueDate, money, since == null ? null : since.toInstant());
    }

    /**
     * One record waiting for this identity. {@code kind}: a stage key of the work queue. {@code recordId}: the
     * purchase order, reading, invoice or approval request it is about. {@code reference}: its number (the file name for
     * a reading). {@code supplier}, {@code dueDate} and {@code amount} are null where they do not apply.
     */
    public record Task(String kind, UUID recordId, String reference, String supplier, LocalDate dueDate,
            CurrencyAmount amount, Instant since) {
    }

    /** {@code today}: the UTC date due dates are compared with. Oldest first. */
    public record TaskList(LocalDate today, List<Task> tasks, boolean truncated) {
    }
}
