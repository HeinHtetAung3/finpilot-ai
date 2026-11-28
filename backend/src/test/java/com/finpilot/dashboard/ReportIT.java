package com.finpilot.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;
import com.finpilot.support.TestSessions;

import tools.jackson.databind.JsonNode;

/** Reports & analytics (D2) on the seeded workspace: invoice-date period, per currency, own workspace only. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class ReportIT {

    private static final String REPORTS = "/api/v1/reports";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private DemoApiClient api;
    private DemoSession session;
    private UUID workspace;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
        workspace = TestSessions.workspaceOf(jdbc, session.token());
    }

    @Test
    void theSeededWorkspaceInTheDefaultPeriod() {
        JsonNode r = report("");

        assertThat(r.get("status").toString()).isEqualTo(
                "{\"draft\":3,\"pendingApproval\":2,\"approved\":0,\"rejected\":1,\"paymentReady\":1}");
        assertThat(r.get("matching").toString()).isEqualTo("{\"matched\":5,\"exception\":2,\"notMatched\":0}");
        assertThat(r.get("approvals").get("decided").asLong()).isEqualTo(2); // AP-000006 approved, AP-000007 rejected
        assertThat(r.get("approvals").get("pending").asLong()).isEqualTo(2);

        // Totals per currency, checked against a plain sum; never one figure across currencies.
        for (JsonNode total : r.get("totalsByCurrency")) {
            String expected = jdbc.queryForObject("SELECT to_char(sum(total_amount), 'FM9999999990.00')"
                    + " FROM invoices WHERE workspace_id = ? AND currency = ?", String.class, workspace,
                    total.get("currency").asString());
            assertThat(total.get("totalAmount").asString()).isEqualTo(expected);
        }
        assertThat(r.get("totalsByCurrency").findValuesAsString("currency")).containsExactly("EUR", "GBP", "USD");

        // Exceptions by reason match the exceptions of the period's invoices.
        long raised = 0;
        for (JsonNode reason : r.get("exceptionsByReason")) {
            raised += reason.get("raised").asLong();
        }
        assertThat(raised).isEqualTo(jdbc.queryForObject(
                "SELECT count(*) FROM ap_exceptions WHERE workspace_id = ?", Long.class, workspace));

        // Supplier totals leave rejected invoices out (AP-000007 of Bluepeak was rejected).
        String bluepeakUsd = jdbc.queryForObject("""
                SELECT to_char(sum(i.total_amount), 'FM9999999990.00') FROM invoices i
                  JOIN suppliers s ON s.id = i.supplier_id
                 WHERE i.workspace_id = ? AND s.supplier_code = 'BLUEPEAK-03' AND i.currency = 'USD'
                   AND i.status <> 'REJECTED'""", String.class, workspace);
        JsonNode bluepeak = null;
        for (JsonNode row : r.get("suppliers")) {
            if (row.get("supplierCode").asString().equals("BLUEPEAK-03") && row.get("currency").asString().equals("USD")) {
                bluepeak = row;
            }
        }
        assertThat(bluepeak).isNotNull();
        assertThat(bluepeak.get("totalAmount").asString()).isEqualTo(bluepeakUsd);
    }

    @Test
    void aPeriodCoversOnlyInvoicesDatedInItAndOnlyThisWorkspace() {
        jdbc.update("UPDATE invoices SET invoice_date = '2025-01-15', due_date = NULL"
                + " WHERE workspace_id = ? AND reference = 'AP-000004'", workspace);
        DemoSession other = api.startDemo();
        jdbc.update("UPDATE invoices SET invoice_date = '2025-01-15', due_date = NULL"
                + " WHERE workspace_id = ? AND reference = 'AP-000005'", TestSessions.workspaceOf(jdbc, other.token()));

        JsonNode r = report("?from=2025-01-01&to=2025-01-31");

        assertThat(r.get("from").asString()).isEqualTo("2025-01-01");
        assertThat(r.get("to").asString()).isEqualTo("2025-01-31");
        assertThat(r.get("totalsByCurrency").toString())
                .isEqualTo("[{\"currency\":\"GBP\",\"invoices\":1,\"totalAmount\":\"588.00\"}]");
        assertThat(r.get("status").get("pendingApproval").asLong()).isEqualTo(1);
        assertThat(r.get("matching").get("matched").asLong()).isEqualTo(1);
        assertThat(r.get("exceptionsByReason").size()).isZero();
        assertThat(r.get("suppliers").size()).isEqualTo(1);
        assertThat(r.get("suppliers").get(0).get("supplierCode").asString()).isEqualTo("HARBOR-01");
        assertThat(r.get("approvals").toString())
                .isEqualTo("{\"decided\":0,\"pending\":1,\"averageMinutes\":null,\"longestMinutes\":null}");
    }

    @Test
    void refusesAnUnusablePeriod() {
        assertThat(code(api.send("GET", REPORTS + "?from=2025-02-01&to=2025-01-01", session.token(), null, null)))
                .isEqualTo("INVALID_PERIOD");
        assertThat(code(api.send("GET", REPORTS + "?from=2024-01-01&to=2025-01-01", session.token(), null, null)))
                .isEqualTo("INVALID_PERIOD");
        assertThat(code(api.send("GET", REPORTS + "?to=soon", session.token(), null, null))).isEqualTo("BAD_REQUEST");
    }

    @Test
    void everyIdentityMayReadItButOnlyWithASession() {
        Response switched = api.send("PUT", "/api/v1/demo/session/actor", session.token(), session.csrfToken(),
                "{\"actorId\":\"" + session.actorIdWithTitle("Approver") + "\"}");
        assertThat(api.send("GET", REPORTS, DemoSession.from(switched).token(), null, null).status()).isEqualTo(200);
        assertThat(api.send("GET", REPORTS, null, null, null).status()).isIn(401, 403);
    }

    private JsonNode report(String query) {
        Response response = api.send("GET", REPORTS + query, session.token(), null, null);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.jsonBody();
    }

    private static String code(Response response) {
        assertThat(response.status()).as(response.body()).isEqualTo(400);
        return response.jsonBody().get("code").asString();
    }
}
