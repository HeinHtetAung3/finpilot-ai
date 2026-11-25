package com.finpilot.approval.seed;

import org.springframework.stereotype.Component;

import com.finpilot.approval.application.ApprovalService;
import com.finpilot.demo.domain.ActorKey;
import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.SeededIdentities;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.invoice.seed.SeededInvoices;

/**
 * Seed version 7 (scenario 6): two invoices on PO-000001 wait for approval, submitted through the same matching and
 * request rules as the API. AP-000004 was submitted by the AP Clerk (Jordan), so the Approver or the Finance Manager
 * can decide it; AP-000005 was submitted by the Finance Manager (Morgan), so only the Approver (Sam) can, which
 * shows maker-checker when Morgan opens it. AP-000001 stays a matched draft for the visitor to submit.
 */
@Component
public class ApprovalSeeder implements WorkspaceSeeder {

    private final ApprovalService approvals;

    public ApprovalSeeder(ApprovalService approvals) {
        this.approvals = approvals;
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
    }
}
