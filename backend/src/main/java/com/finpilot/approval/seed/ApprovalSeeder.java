package com.finpilot.approval.seed;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.finpilot.approval.application.ApprovalService;
import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.SeededIdentities;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.invoice.application.InvoiceWorkflow;
import com.finpilot.invoice.seed.SeededInvoices;

/**
 * Seed version 7 (scenario 6): two invoices on PO-000001 wait for approval, submitted through the same matching and
 * request rules as the API. AP-000004 was submitted by the AP Clerk (Jordan), so the Approver or the Finance Manager
 * can decide it; AP-000005 was submitted by the Finance Manager (Morgan), so only the Approver (Sam) can, which
 * shows maker-checker when Morgan opens it. AP-000001 stays a matched draft for the visitor to submit. Seed v8 adds
 * AP-000006 (approved by Sam, then payment-ready) and AP-000007 (rejected by Sam with a reason, ready to revise).
 */
@Component
public class ApprovalSeeder implements WorkspaceSeeder {

    /** Synthetic, and the kind of reason that leads to a revision rather than a dead end. */
    static final String REJECTION_REASON = "Charged to the wrong cost centre: please confirm the department with the"
            + " supplier and resubmit (synthetic).";

    private final ApprovalService approvals;
    private final InvoiceWorkflow workflow;

    public ApprovalSeeder(ApprovalService approvals, InvoiceWorkflow workflow) {
        this.approvals = approvals;
        this.workflow = workflow;
    }

    @Override
    public int order() {
        return 600;
    }

    @Override
    public String name() {
        return "approvals";
    }

    @Override
    public void seed(SeedContext context) {
        SeededInvoices invoices = context.require(SeededInvoices.class);
        SeededIdentities identities = context.require(SeededIdentities.class);
        approvals.submitForSeed(context.workspaceId(), invoices.id("AP-000004"),
                identities.get(ActorKey.CLERK).getId());
        approvals.submitForSeed(context.workspaceId(), invoices.id("AP-000005"),
                identities.get(ActorKey.MANAGER).getId());

        // Seed v8: the rest of the lifecycle, so every status exists from the start.
        UUID clerk = identities.get(ActorKey.CLERK).getId();
        UUID approver = identities.get(ActorKey.APPROVER).getId();
        UUID paid = approvals.submitForSeed(context.workspaceId(), invoices.id("AP-000006"), clerk);
        approvals.decideForSeed(context.workspaceId(), paid, approver, true, null);
        workflow.markPaymentReadyForSeed(context.workspaceId(), invoices.id("AP-000006"), clerk);
        UUID rejected = approvals.submitForSeed(context.workspaceId(), invoices.id("AP-000007"), clerk);
        approvals.decideForSeed(context.workspaceId(), rejected, approver, false, REJECTION_REASON);
    }
}
