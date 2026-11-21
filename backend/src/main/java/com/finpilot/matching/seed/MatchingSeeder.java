package com.finpilot.matching.seed;

import java.util.List;

import org.springframework.stereotype.Component;

import com.finpilot.demo.seed.SeedContext;
import com.finpilot.demo.seed.WorkspaceSeeder;
import com.finpilot.invoice.seed.SeededInvoices;
import com.finpilot.matching.application.MatchingService;

/**
 * Seed version 6: one matching run on each scenario draft, through the same engine and exception rules as the API
 * (as SYSTEM), so a new demo starts with a matched invoice and two real open exceptions (business-workflows §5.1):
 * AP-000001 matched, AP-000002 quantity exceeds receipts, AP-000003 unit price mismatch.
 */
@Component
public class MatchingSeeder implements WorkspaceSeeder {

    static final List<String> MATCHED_ON_SEED = List.of("AP-000001", "AP-000002", "AP-000003");

    private final MatchingService matching;

    public MatchingSeeder(MatchingService matching) {
        this.matching = matching;
    }

    @Override
    public int order() {
        return 500;
    }

    @Override
    public String name() {
        return "matching";
    }

    @Override
    public void seed(SeedContext context) {
        SeededInvoices invoices = context.require(SeededInvoices.class);
        for (String reference : MATCHED_ON_SEED) {
            matching.execute(context.workspaceId(), invoices.id(reference), "MANUAL", null);
        }
    }
}
