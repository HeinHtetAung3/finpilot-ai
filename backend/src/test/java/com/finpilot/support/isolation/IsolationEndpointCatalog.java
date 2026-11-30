package com.finpilot.support.isolation;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;

/**
 * Every {@code /api/v1} endpoint, with the ways visitor B tries to misuse it against visitor A
 * (docs/security-design.md §12.1). {@code WorkspaceIsolationIT} turns each attack into a test that checks the
 * expected status, that the response leaks none of A's identifiers, and that A's data is byte-for-byte unchanged.
 *
 * <p><b>Adding an endpoint?</b> Add it here with at least one attack. The completeness test fails for any mapped
 * endpoint that is missing (and for catalogue entries whose endpoint no longer exists).
 */
public final class IsolationEndpointCatalog {

    private static final String SWITCH_BODY = "{\"actorId\":\"%s\"}";
    private static final String RESET_BODY = "{\"confirmation\":\"RESET\"}";
    private static final String NEW_SUPPLIER_BODY = """
            {"supplierCode":"ATTACKER-01","name":"Attacker Test Supplier","defaultCurrency":"USD",\
            "paymentTermsDays":30}""";
    private static final String UPDATE_SUPPLIER_BODY = """
            {"name":"Hijacked","defaultCurrency":"USD","paymentTermsDays":0,"version":0}""";

    private IsolationEndpointCatalog() {
    }

    /** How an endpoint relates to workspaces. */
    public enum Exposure {
        /** No session needed (health-style or "start demo"). */
        PUBLIC,
        /** Acts only on the caller's own session; takes no identifiers. */
        CALLER_SESSION,
        /** Takes identifiers (path or body) that must resolve inside the caller's workspace only. */
        WORKSPACE_REFERENCE
    }

    public record ApiEndpoint(String method, String path) implements Comparable<ApiEndpoint> {

        @Override
        public int compareTo(ApiEndpoint other) {
            return toString().compareTo(other.toString());
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    /** One misuse attempt by B, and the status that proves it was contained. */
    public record Attack(String description, Function<TwoWorkspaces, Response> call, int expectedStatus) {
    }

    public record Entry(ApiEndpoint endpoint, Exposure exposure, List<Attack> attacks) {

        public Entry {
            Objects.requireNonNull(endpoint);
            if (attacks.isEmpty()) {
                throw new IllegalArgumentException(endpoint + " needs at least one attack");
            }
        }
    }

    public static List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/system/ping"), Exposure.PUBLIC, List.of(
                new Attack("B pings the API", w -> w.api().send("GET", "/api/v1/system/ping", null, null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/demo/sessions"), Exposure.PUBLIC, List.of(
                new Attack("B starts another demo while holding a session",
                        w -> w.api().send("POST", "/api/v1/demo/sessions", w.attacker().token(), null, null), 201))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/demo/session"), Exposure.CALLER_SESSION, List.of(
                new Attack("B reads its session (must list only B's identities)",
                        w -> w.api().send("GET", "/api/v1/demo/session", w.attacker().token(), null, null), 200))));

        entries.add(new Entry(new ApiEndpoint("PUT", "/api/v1/demo/session/actor"), Exposure.WORKSPACE_REFERENCE,
                List.of(
                        switchToVictimActor("AP Clerk"),
                        switchToVictimActor("Approver"),
                        switchToVictimActor("Finance Manager"),
                        new Attack("B sends A's workspace id as an extra field",
                                w -> w.api().send("PUT", "/api/v1/demo/session/actor", w.attacker().token(),
                                        w.attacker().csrfToken(),
                                        "{\"actorId\":\"" + w.attacker().actorIdWithTitle("Approver")
                                                + "\",\"workspaceId\":\"" + w.victimWorkspace() + "\"}"),
                                400),
                        new Attack("B uses A's CSRF token with its own cookie",
                                w -> w.api().send("PUT", "/api/v1/demo/session/actor", w.attacker().token(),
                                        w.victim().csrfToken(),
                                        SWITCH_BODY.formatted(w.attacker().actorIdWithTitle("Approver"))),
                                403))));

        // I-8: resetting B's workspace must leave A's workspace, session and audit untouched.
        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/demo/workspace/reset"), Exposure.CALLER_SESSION,
                List.of(
                        new Attack("B resets its own workspace",
                                w -> w.api().send("POST", "/api/v1/demo/workspace/reset", w.attacker().token(),
                                        w.attacker().csrfToken(), RESET_BODY),
                                200),
                        new Attack("B tries to reset with A's CSRF token",
                                w -> w.api().send("POST", "/api/v1/demo/workspace/reset", w.attacker().token(),
                                        w.victim().csrfToken(), RESET_BODY),
                                403),
                        new Attack("B names A's workspace in the reset request",
                                w -> w.api().send("POST", "/api/v1/demo/workspace/reset", w.attacker().token(),
                                        w.attacker().csrfToken(),
                                        "{\"confirmation\":\"RESET\",\"workspaceId\":\"" + w.victimWorkspace() + "\"}"),
                                400))));

        // --- Suppliers (Phase 4) ---
        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/suppliers"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists suppliers (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/suppliers?size=100", w.attacker().token(), null, null),
                        200),
                new Attack("B searches for A's supplier name (finds only its own seeded copy)",
                        w -> w.api().send("GET", "/api/v1/suppliers?q=Harbor", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/suppliers"), Exposure.CALLER_SESSION, List.of(
                new Attack("B creates a supplier in its own workspace",
                        w -> w.api().send("POST", "/api/v1/suppliers", w.attacker().token(),
                                w.attacker().csrfToken(), NEW_SUPPLIER_BODY),
                        201))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/suppliers/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's supplier by id",
                        w -> w.api().send("GET", "/api/v1/suppliers/" + w.victimSupplierId("HARBOR-01"),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("PUT", "/api/v1/suppliers/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B updates A's supplier by id",
                        w -> w.api().send("PUT", "/api/v1/suppliers/" + w.victimSupplierId("HARBOR-01"),
                                w.attacker().token(), w.attacker().csrfToken(), UPDATE_SUPPLIER_BODY),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/suppliers/{id}/deactivate"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B deactivates A's active supplier",
                        w -> w.api().send("POST", "/api/v1/suppliers/" + w.victimSupplierId("HARBOR-01")
                                + "/deactivate", w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/suppliers/{id}/reactivate"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reactivates A's inactive supplier",
                        w -> w.api().send("POST", "/api/v1/suppliers/" + w.victimSupplierId("ORBIT-04")
                                + "/reactivate", w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        // --- Purchase orders (Phase 5) ---
        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/purchase-orders"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists purchase orders (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/purchase-orders?size=100", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/purchase-orders"), Exposure.WORKSPACE_REFERENCE,
                List.of(
                        new Attack("B creates a PO with its own supplier",
                                w -> w.api().send("POST", "/api/v1/purchase-orders", w.attacker().token(),
                                        w.attacker().csrfToken(), poBody(w.attackerSupplierId("HARBOR-01"), null)),
                                201),
                        // I-3: a body reference to another workspace's record behaves exactly like a missing one.
                        new Attack("B creates a PO referencing A's supplier",
                                w -> w.api().send("POST", "/api/v1/purchase-orders", w.attacker().token(),
                                        w.attacker().csrfToken(), poBody(w.victimSupplierId("HARBOR-01"), null)),
                                422))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/purchase-orders/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's purchase order",
                        w -> w.api().send("GET", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000001"),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("PUT", "/api/v1/purchase-orders/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B rewrites A's draft purchase order",
                        w -> w.api().send("PUT", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000005"),
                                w.attacker().token(), w.attacker().csrfToken(),
                                poBody(w.attackerSupplierId("HARBOR-01"), 0L)),
                        404))));

        entries.add(new Entry(new ApiEndpoint("DELETE", "/api/v1/purchase-orders/{id}"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B discards A's draft purchase order",
                        w -> w.api().send("DELETE", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000005"),
                                w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/purchase-orders/{id}/issue"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B issues A's draft purchase order",
                        w -> w.api().send("POST", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000005")
                                + "/issue", w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/purchase-orders/{id}/cancel"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B cancels A's issued purchase order",
                        w -> w.api().send("POST", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000001")
                                + "/cancel", w.attacker().token(), w.attacker().csrfToken(),
                                "{\"reason\":\"Cancelled by somebody else entirely\"}"),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/purchase-orders/{id}/close"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B short-closes A's partly received purchase order",
                        w -> w.api().send("POST", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000002")
                                + "/close", w.attacker().token(), w.attacker().csrfToken(),
                                "{\"reason\":\"Closed by somebody else entirely\"}"),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/purchase-orders/{id}/receipts"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(
                        new Attack("B receives goods on A's purchase order",
                                w -> w.api().send("POST", "/api/v1/purchase-orders/"
                                        + w.victimPurchaseOrderId("PO-000002") + "/receipts", w.attacker().token(),
                                        w.attacker().csrfToken(), receiptBody(w.victimPurchaseOrderLineId("PO-000002")),
                                        Map.of("Idempotency-Key", "isolation-probe-1")),
                                404),
                        // I-3: B's own order, but a line id of A's order in the body.
                        new Attack("B receives A's PO line on its own purchase order",
                                w -> w.api().send("POST", "/api/v1/purchase-orders/"
                                        + w.attackerPurchaseOrderId("PO-000002") + "/receipts", w.attacker().token(),
                                        w.attacker().csrfToken(), receiptBody(w.victimPurchaseOrderLineId("PO-000002")),
                                        Map.of("Idempotency-Key", "isolation-probe-2")),
                                422),
                        new Attack("B posts a receipt on its own purchase order",
                                w -> w.api().send("POST", "/api/v1/purchase-orders/"
                                        + w.attackerPurchaseOrderId("PO-000002") + "/receipts", w.attacker().token(),
                                        w.attacker().csrfToken(),
                                        receiptBody(w.attackerPurchaseOrderLineId("PO-000002")),
                                        Map.of("Idempotency-Key", "isolation-probe-3")),
                                201))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/purchase-orders/{id}/receipts"),
                Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads receiving progress of A's purchase order",
                        w -> w.api().send("GET", "/api/v1/purchase-orders/" + w.victimPurchaseOrderId("PO-000002")
                                + "/receipts", w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/goods-receipts"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists goods receipts (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/goods-receipts?size=100", w.attacker().token(), null, null),
                        200),
                new Attack("B filters goods receipts by A's purchase order (empty page)",
                        w -> w.api().send("GET", "/api/v1/goods-receipts?purchaseOrderId="
                                + w.victimPurchaseOrderId("PO-000002"), w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/goods-receipts/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's goods receipt",
                        w -> w.api().send("GET", "/api/v1/goods-receipts/" + w.victimReceiptId("GR-000002"),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists invoices (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/invoices?size=100", w.attacker().token(), null, null),
                        200),
                new Attack("B filters invoices by A's supplier (empty page)",
                        w -> w.api().send("GET", "/api/v1/invoices?supplierId=" + w.victimSupplierId("BLUEPEAK-03"),
                                w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices"), Exposure.WORKSPACE_REFERENCE, List.of(
                new Attack("B creates an invoice with its own supplier",
                        w -> w.api().send("POST", "/api/v1/invoices", w.attacker().token(), w.attacker().csrfToken(),
                                invoiceBody(w.attackerSupplierId("HARBOR-01"), null, null)),
                        201),
                // I-3: every body reference to another workspace's record behaves exactly like a missing one.
                new Attack("B creates an invoice referencing A's supplier",
                        w -> w.api().send("POST", "/api/v1/invoices", w.attacker().token(), w.attacker().csrfToken(),
                                invoiceBody(w.victimSupplierId("HARBOR-01"), null, null)),
                        422),
                new Attack("B creates an invoice referencing A's purchase order",
                        w -> w.api().send("POST", "/api/v1/invoices", w.attacker().token(), w.attacker().csrfToken(),
                                invoiceBody(w.attackerSupplierId("HARBOR-01"), w.victimPurchaseOrderId("PO-000001"),
                                        null)),
                        422),
                new Attack("B bills a PO line of A's purchase order",
                        w -> w.api().send("POST", "/api/v1/invoices", w.attacker().token(), w.attacker().csrfToken(),
                                invoiceBody(w.attackerSupplierId("HARBOR-01"), null,
                                        w.victimPurchaseOrderLineId("PO-000001"))),
                        422))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's invoice",
                        w -> w.api().send("GET", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001"),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("PUT", "/api/v1/invoices/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B rewrites A's draft invoice",
                        w -> w.api().send("PUT", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001"),
                                w.attacker().token(), w.attacker().csrfToken(),
                                invoiceBody(w.attackerSupplierId("HARBOR-01"), null, null).replace(
                                        "\"lines\"", "\"version\":0,\"lines\"")),
                        404))));

        entries.add(new Entry(new ApiEndpoint("DELETE", "/api/v1/invoices/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B discards A's draft invoice",
                        w -> w.api().send("DELETE", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001"),
                                w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices/{id}/history"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads the history of A's invoice",
                        w -> w.api().send("GET", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001") + "/history",
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices/{invoiceId}/documents"),
                Exposure.WORKSPACE_REFERENCE, List.of(
                        new Attack("B uploads a document to A's invoice",
                                w -> w.api().upload("/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                        + "/documents", w.attacker().token(), w.attacker().csrfToken(), "x.pdf",
                                        "application/pdf", TwoWorkspaces.VICTIM_PDF),
                                404),
                        new Attack("B uploads a document to its own invoice",
                                w -> w.api().upload("/api/v1/invoices/" + w.attackerInvoiceId("AP-000001")
                                        + "/documents", w.attacker().token(), w.attacker().csrfToken(), "x.pdf",
                                        "application/pdf", TwoWorkspaces.VICTIM_PDF),
                                201))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices/{invoiceId}/documents/{documentId}/content"),
                Exposure.WORKSPACE_REFERENCE, List.of(
                        new Attack("B downloads A's document",
                                w -> w.api().send("GET", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                        + "/documents/" + w.victimDocumentId() + "/content", w.attacker().token(),
                                        null, null),
                                404),
                        // A's document id under B's own invoice: the document lookup is scoped too.
                        new Attack("B downloads A's document through its own invoice",
                                w -> w.api().send("GET", "/api/v1/invoices/" + w.attackerInvoiceId("AP-000001")
                                        + "/documents/" + w.victimDocumentId() + "/content", w.attacker().token(),
                                        null, null),
                                404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices/{invoiceId}/documents/{documentId}/preview"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B previews A's document",
                        w -> w.api().send("GET", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                + "/documents/" + w.victimDocumentId() + "/preview", w.attacker().token(),
                                null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("DELETE", "/api/v1/invoices/{invoiceId}/documents/{documentId}"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B removes A's document",
                        w -> w.api().send("DELETE", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                + "/documents/" + w.victimDocumentId(), w.attacker().token(),
                                w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices/{id}/match"), Exposure.WORKSPACE_REFERENCE,
                List.of(
                        new Attack("B runs matching on A's invoice",
                                w -> w.api().send("POST", "/api/v1/invoices/" + w.victimInvoiceId("AP-000002")
                                        + "/match", w.attacker().token(), w.attacker().csrfToken(), null),
                                404),
                        new Attack("B runs matching on its own invoice",
                                w -> w.api().send("POST", "/api/v1/invoices/" + w.attackerInvoiceId("AP-000002")
                                        + "/match", w.attacker().token(), w.attacker().csrfToken(), null),
                                200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/invoices/{id}/matching-results"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B reads the matching history of A's invoice",
                        w -> w.api().send("GET", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                + "/matching-results", w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/matching-results/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's matching result",
                        w -> w.api().send("GET", "/api/v1/matching-results/" + w.victimMatchingRunId(),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/matching-results/{id}/explanation"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B has A's matching result explained",
                        w -> w.api().send("POST", "/api/v1/matching-results/" + w.victimMatchingRunId()
                                + "/explanation", w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/assistant/questions"), Exposure.CALLER_SESSION,
                List.of(new Attack("B asks the assistant about blocked invoices (answers from B's data only)",
                        w -> w.api().send("POST", "/api/v1/assistant/questions", w.attacker().token(),
                                w.attacker().csrfToken(), "{\"question\":\"Which invoices are blocked?\"}"),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/exceptions"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists exceptions (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/exceptions?status=ALL&size=100", w.attacker().token(),
                                null, null),
                        200),
                new Attack("B filters exceptions by A's invoice (empty page)",
                        w -> w.api().send("GET", "/api/v1/exceptions?invoiceId=" + w.victimInvoiceId("AP-000002"),
                                w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/exceptions/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's exception",
                        w -> w.api().send("GET", "/api/v1/exceptions/" + w.victimExceptionId(), w.attacker().token(),
                                null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/exceptions/{id}/notes"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B adds a note to A's exception",
                        w -> w.api().send("POST", "/api/v1/exceptions/" + w.victimExceptionId() + "/notes",
                                w.attacker().token(), w.attacker().csrfToken(),
                                "{\"note\":\"Looked into it from another workspace\"}"),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices/{id}/submit"), Exposure.WORKSPACE_REFERENCE,
                List.of(
                        new Attack("B submits A's invoice",
                                w -> w.api().send("POST", "/api/v1/invoices/" + w.victimInvoiceId("AP-000001")
                                        + "/submit", w.attacker().token(), w.attacker().csrfToken(), null),
                                404),
                        new Attack("B assigns its submission to A's approver",
                                w -> w.api().send("POST", "/api/v1/invoices/" + w.attackerInvoiceId("AP-000001")
                                        + "/submit", w.attacker().token(), w.attacker().csrfToken(),
                                        "{\"assignedApproverId\":\"" + w.victim().actorIdWithTitle("Approver")
                                                + "\"}"),
                                422),
                        new Attack("B submits its own invoice",
                                w -> w.api().send("POST", "/api/v1/invoices/" + w.attackerInvoiceId("AP-000001")
                                        + "/submit", w.attacker().token(), w.attacker().csrfToken(), null),
                                201))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices/{id}/revise"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B revises A's invoice",
                        w -> w.api().send("POST", "/api/v1/invoices/" + w.victimInvoiceId("AP-000004") + "/revise",
                                w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/invoices/{id}/payment-ready"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B marks A's invoice payment-ready",
                        w -> w.api().send("POST", "/api/v1/invoices/" + w.victimInvoiceId("AP-000004")
                                + "/payment-ready", w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/approval-requests"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists approval requests (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/approval-requests?status=ALL&size=100",
                                w.attacker().token(), null, null),
                        200),
                new Attack("B filters approval requests by A's invoice (empty page)",
                        w -> w.api().send("GET", "/api/v1/approval-requests?invoiceId="
                                + w.victimInvoiceId("AP-000004"), w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/approval-requests/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's approval request",
                        w -> w.api().send("GET", "/api/v1/approval-requests/" + w.victimApprovalRequestId("AP-000004"),
                                w.attacker().token(), null, null),
                        404))));

        // Deciding needs APPROVER, so B switches to its own Approver first: the 404 then proves scoping, not role.
        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/approval-requests/{id}/approve"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B's approver approves A's request",
                        w -> asAttackerApprover(w, "/api/v1/approval-requests/"
                                + w.victimApprovalRequestId("AP-000004") + "/approve", null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/approval-requests/{id}/reject"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B's approver rejects A's request",
                        w -> asAttackerApprover(w, "/api/v1/approval-requests/"
                                + w.victimApprovalRequestId("AP-000004") + "/reject",
                                "{\"reason\":\"Rejected from another workspace\"}"),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/dashboard/summary"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads the dashboard (only B's figures and activity)",
                        w -> w.api().send("GET", "/api/v1/dashboard/summary", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/audit-events"), Exposure.CALLER_SESSION, List.of(
                new Attack("B lists audit events (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/audit-events?size=100", w.attacker().token(), null, null),
                        200),
                new Attack("B filters audit events by A's invoice (empty page)",
                        w -> w.api().send("GET", "/api/v1/audit-events?entityType=INVOICE&entityId="
                                + w.victimInvoiceId("AP-000001"), w.attacker().token(), null, null),
                        200),
                new Attack("B filters audit events by A's actor (empty page)",
                        w -> w.api().send("GET", "/api/v1/audit-events?actorId="
                                + w.victim().actorIdWithTitle("AP Clerk"), w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/work-queue"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads its work queue (only B's records, see WorkQueueIT)",
                        w -> w.api().send("GET", "/api/v1/work-queue", w.attacker().token(), null, null), 200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/work-queue/tasks"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads its task list (only B's records, see WorkQueueIT)",
                        w -> w.api().send("GET", "/api/v1/work-queue/tasks", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/reports"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads the reports (only B's invoices, see ReportIT)",
                        w -> w.api().send("GET", "/api/v1/reports", w.attacker().token(), null, null), 200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/ai/usage"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads AI usage (only B's workspace is counted, see AiUsageIT)",
                        w -> w.api().send("GET", "/api/v1/ai/usage", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/extractions/options"), Exposure.CALLER_SESSION,
                List.of(new Attack("B reads its own extraction options",
                        w -> w.api().send("GET", "/api/v1/extractions/options", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/extractions"), Exposure.CALLER_SESSION,
                List.of(new Attack("B uploads a document for extraction",
                        w -> w.api().upload("/api/v1/extractions", w.attacker().token(), w.attacker().csrfToken(),
                                "b.pdf", "application/pdf", TwoWorkspaces.VICTIM_PDF),
                        201))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/extractions/samples/{sampleId}"),
                Exposure.CALLER_SESSION, List.of(new Attack("B reads a bundled sample",
                        w -> w.api().send("POST", "/api/v1/extractions/samples/docking-stations",
                                w.attacker().token(), w.attacker().csrfToken(), null),
                        201))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/extractions"), Exposure.CALLER_SESSION,
                List.of(new Attack("B lists extractions (only B's appear)",
                        w -> w.api().send("GET", "/api/v1/extractions?size=100", w.attacker().token(), null, null),
                        200))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/extractions/{id}"), Exposure.WORKSPACE_REFERENCE,
                List.of(new Attack("B reads A's extraction",
                        w -> w.api().send("GET", "/api/v1/extractions/" + w.victimExtractionId(),
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("GET", "/api/v1/extractions/{id}/preview"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B previews A's document waiting for review",
                        w -> w.api().send("GET", "/api/v1/extractions/" + w.victimExtractionId() + "/preview",
                                w.attacker().token(), null, null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/extractions/{id}/confirm"),
                Exposure.WORKSPACE_REFERENCE, List.of(
                        new Attack("B confirms A's extraction with its own supplier",
                                w -> w.api().send("POST", "/api/v1/extractions/" + w.victimExtractionId() + "/confirm",
                                        w.attacker().token(), w.attacker().csrfToken(),
                                        invoiceBody(w.attackerSupplierId("BLUEPEAK-03"), null, null)),
                                404),
                        new Attack("B confirms its own extraction with A's supplier",
                                w -> w.api().send("POST", "/api/v1/extractions/" + w.attackerExtractionId()
                                        + "/confirm", w.attacker().token(), w.attacker().csrfToken(),
                                        invoiceBody(w.victimSupplierId("BLUEPEAK-03"), null, null)),
                                422))));

        entries.add(new Entry(new ApiEndpoint("POST", "/api/v1/extractions/{id}/discard"),
                Exposure.WORKSPACE_REFERENCE, List.of(new Attack("B discards A's extraction",
                        w -> w.api().send("POST", "/api/v1/extractions/" + w.victimExtractionId() + "/discard",
                                w.attacker().token(), w.attacker().csrfToken(), null),
                        404))));

        entries.add(new Entry(new ApiEndpoint("DELETE", "/api/v1/demo/session"), Exposure.CALLER_SESSION, List.of(
                new Attack("B ends its own demo",
                        w -> w.api().send("DELETE", "/api/v1/demo/session", w.attacker().token(),
                                w.attacker().csrfToken(), null),
                        204))));

        return entries;
    }

    private static String poBody(String supplierId, Long version) {
        return """
                {"supplierId":"%s","currency":"USD","orderDate":"2026-01-10",%s
                 "lines":[{"description":"Isolation probe","quantity":"1","unitOfMeasure":"EA","unitPrice":"1.00"}]}"""
                .formatted(supplierId, version == null ? "" : "\"version\":" + version + ",");
    }

    private static String invoiceBody(String supplierId, String purchaseOrderId, String purchaseOrderItemId) {
        return """
                {"supplierId":"%s","purchaseOrderId":%s,"invoiceNumber":"ISO-1","invoiceDate":"2026-01-10",
                 "currency":"GBP","subtotalAmount":"1.00","taxAmount":"0.00","totalAmount":"1.00",
                 "lines":[{"purchaseOrderItemId":%s,"description":"Isolation probe","quantity":"1","unitPrice":"1"}]}"""
                .formatted(supplierId, quoted(purchaseOrderId), quoted(purchaseOrderItemId));
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String receiptBody(String purchaseOrderItemId) {
        return """
                {"receivedDate":"%s","lines":[{"purchaseOrderItemId":"%s","quantity":"1"}]}"""
                .formatted(LocalDate.now(ZoneOffset.UTC), purchaseOrderItemId);
    }

    /** B switches its session to its own Approver (new token) and POSTs as that identity. */
    private static Response asAttackerApprover(TwoWorkspaces w, String path, String body) {
        DemoSession approver = DemoSession.from(w.api().send("PUT", "/api/v1/demo/session/actor",
                w.attacker().token(), w.attacker().csrfToken(),
                SWITCH_BODY.formatted(w.attacker().actorIdWithTitle("Approver"))));
        return w.api().send("POST", path, approver.token(), approver.csrfToken(), body);
    }

    private static Attack switchToVictimActor(String title) {
        return new Attack("B switches to A's " + title,
                w -> w.api().send("PUT", "/api/v1/demo/session/actor", w.attacker().token(),
                        w.attacker().csrfToken(), SWITCH_BODY.formatted(w.victim().actorIdWithTitle(title))),
                404);
    }

    /** Mapped endpoints that have no catalogue entry — each one is an isolation gap. */
    public static Set<ApiEndpoint> uncatalogued(Collection<ApiEndpoint> mapped, Collection<Entry> catalog) {
        Set<ApiEndpoint> missing = new TreeSet<>(mapped);
        catalog.forEach(entry -> missing.remove(entry.endpoint()));
        return missing;
    }

    /** Catalogue entries whose endpoint no longer exists — the catalogue must not drift. */
    public static Set<ApiEndpoint> stale(Collection<ApiEndpoint> mapped, Collection<Entry> catalog) {
        Set<ApiEndpoint> stale = new TreeSet<>();
        catalog.forEach(entry -> stale.add(entry.endpoint()));
        stale.removeAll(mapped);
        return stale;
    }
}
