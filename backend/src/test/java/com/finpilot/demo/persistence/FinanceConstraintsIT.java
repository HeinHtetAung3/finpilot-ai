package com.finpilot.demo.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.TestSessions;

/**
 * The database's own guard on finance data: even an UPDATE that bypasses the application is refused by the named
 * CHECK constraint, and the row stays as it was. Where one change would break two rules (a zero quantity also breaks
 * the line amount), the other column is adjusted so that exactly the rule under test is broken. One corruption per row, applied to a seeded record of a fresh
 * workspace in {@code finpilot_test}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class FinanceConstraintsIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID workspace;

    @BeforeEach
    void setUp() {
        workspace = TestSessions.workspaceOf(jdbc, new DemoApiClient(port).startDemo().token());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            negative invoice total            | invoices             | total_amount = -1                          | ck_invoices_amounts
            negative tax                      | invoices             | tax_amount = -0.01                         | ck_invoices_amounts
            currency outside USD/EUR/GBP      | invoices             | currency = 'JPY'                           | ck_invoices_currency
            due before invoice date           | invoices             | due_date = invoice_date - 1                | ck_invoices_due_date
            unknown invoice status            | invoices             | status = 'PAID'                            | ck_invoices_status
            unknown match status              | invoices             | match_status = 'WAIVED'                    | ck_invoices_match_status
            payment-ready without timestamp   | invoices             | status = 'PAYMENT_READY'                   | ck_invoices_payment_ready
            revision zero                     | invoices             | revision = 0                               | ck_invoices_revision
            malformed reference               | invoices             | reference = 'X-1'                          | ck_invoices_reference
            invoice line amount not qty×price | invoice_items        | line_amount = line_amount + 0.01           | ck_invoice_items_line_amount
            zero invoiced quantity            | invoice_items        | quantity = 0, line_amount = 0              | ck_invoice_items_quantity
            negative invoice unit price       | invoice_items        | unit_price = -1, line_amount = -quantity   | ck_invoice_items_unit_price
            PO line amount not qty×price      | purchase_order_items | line_amount = line_amount + 1              | ck_purchase_order_items_line_amount
            zero ordered quantity             | purchase_order_items | quantity = 0, line_amount = 0              | ck_purchase_order_items_quantity
            PO currency outside the list      | purchase_orders      | currency = 'CHF'                           | ck_purchase_orders_currency
            issued PO without issue time      | purchase_orders      | issued_at = NULL                           | ck_purchase_orders_issued_consistent
            payment terms above 180 days      | suppliers            | payment_terms_days = 181                   | ck_suppliers_payment_terms
            inactive without deactivation     | suppliers            | status = 'INACTIVE'                        | ck_suppliers_deactivation_consistent
            exception resolved without time   | ap_exceptions        | status = 'RESOLVED'                        | ck_ap_exceptions_resolved_consistent
            unknown discrepancy code          | ap_exceptions        | code = 'WAIVED'                            | ck_ap_exceptions_code
            request for revision zero         | approval_requests    | invoice_revision = 0                       | ck_approval_requests_revision
            decided request without time      | approval_requests    | status = 'APPROVED'                        | ck_approval_requests_decided
            """)
    void theDatabaseRefusesCorruptFinanceData(String what, String table, String change, String constraint) {
        String where = " WHERE workspace_id = ? AND " + rowOf(table);
        String before = jdbc.queryForObject("SELECT t::text FROM " + table + " t" + where + " LIMIT 1", String.class,
                workspace);

        assertThatThrownBy(() -> jdbc.update("UPDATE " + table + " SET " + change + where, workspace)).as(what)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);

        assertThat(jdbc.queryForObject("SELECT t::text FROM " + table + " t" + where + " LIMIT 1", String.class,
                workspace)).as("unchanged").isEqualTo(before);
    }

    @Test
    void approvingOnesOwnSubmissionIsRefusedEvenWithoutTheApplication() {
        String request = jdbc.queryForObject("SELECT id::text FROM approval_requests WHERE workspace_id = ?"
                + " AND status = 'PENDING' LIMIT 1", String.class, workspace);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO approval_decisions (id, workspace_id, approval_request_id, decision, decided_by_actor_id,
                                                submitted_by_actor_id, decided_at)
                SELECT gen_random_uuid(), workspace_id, id, 'APPROVED', submitted_by_actor_id, submitted_by_actor_id,
                       now()
                  FROM approval_requests WHERE id = ?::uuid""", request))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_approval_decisions_maker_checker");
    }

    /** One seeded row per table, chosen so the corruption is the only thing wrong with it. */
    private static String rowOf(String table) {
        return switch (table) {
            case "invoices" -> "reference = 'AP-000001'";
            // The outer condition already limits the row to this workspace.
            case "invoice_items" -> "invoice_id IN (SELECT id FROM invoices WHERE reference = 'AP-000001')";
            case "purchase_order_items" -> "line_number = 1 AND purchase_order_id IN"
                    + " (SELECT id FROM purchase_orders WHERE po_number = 'PO-000002')";
            case "purchase_orders" -> "po_number = 'PO-000002'";
            case "suppliers" -> "supplier_code = 'HARBOR-01'";
            case "ap_exceptions" -> "status = 'OPEN'";
            case "approval_requests" -> "status = 'PENDING'";
            default -> throw new IllegalArgumentException(table);
        };
    }
}
