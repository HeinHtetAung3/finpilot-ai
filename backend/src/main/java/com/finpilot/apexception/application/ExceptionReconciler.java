package com.finpilot.apexception.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.apexception.persistence.ApExceptionEntity;
import com.finpilot.apexception.persistence.ApExceptionEntity.Finding;
import com.finpilot.apexception.persistence.ApExceptionEventEntity;
import com.finpilot.apexception.persistence.ApExceptionEventRepository;
import com.finpilot.apexception.persistence.ApExceptionRepository;

/**
 * Keeps an invoice's exceptions in step with its latest matching run (business-workflows §3.5), inside the run's
 * transaction and under its invoice row lock:
 * <ul>
 *   <li>a blocking finding with no open exception for the same issue (code + line) opens one (WF-40: at most one
 *       open per issue, guaranteed by a partial unique index), linked to the issue's earlier resolved exception if
 *       it has come back;</li>
 *   <li>an open exception the run finds again stays open and takes the newest explanation;</li>
 *   <li>an open exception the run no longer finds is resolved as {@code DATA_CORRECTED} (WF-41: the only way).</li>
 * </ul>
 */
@Service
public class ExceptionReconciler {

    private final ApExceptionRepository exceptions;
    private final ApExceptionEventRepository events;

    public ExceptionReconciler(ApExceptionRepository exceptions, ApExceptionEventRepository events) {
        this.exceptions = exceptions;
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Reconciled reconcile(UUID workspaceId, UUID invoiceId, UUID runId, List<Finding> blockingFindings,
            Instant now) {
        List<ApExceptionEntity> open = new ArrayList<>(
                exceptions.findByWorkspaceIdAndInvoiceIdAndStatus(workspaceId, invoiceId, ApExceptionEntity.OPEN));
        List<ApExceptionEntity> resolvedBefore =
                exceptions.findByWorkspaceIdAndInvoiceIdAndStatus(workspaceId, invoiceId, ApExceptionEntity.RESOLVED);
        int opened = 0;
        List<ApExceptionEntity> stillFound = new ArrayList<>();
        for (Finding finding : blockingFindings) {
            ApExceptionEntity existing = open.stream()
                    .filter(e -> e.sameIssue(finding.code(), finding.invoiceLineNumber()))
                    .findFirst().orElse(null);
            if (existing != null) {
                if (!stillFound.contains(existing)) {
                    existing.seenAgain(finding, runId);
                    exceptions.save(existing);
                    stillFound.add(existing);
                }
                continue;
            }
            UUID previous = resolvedBefore.stream()
                    .filter(e -> e.sameIssue(finding.code(), finding.invoiceLineNumber()))
                    .max(Comparator.comparing(ApExceptionEntity::getResolvedAt))
                    .map(ApExceptionEntity::getId).orElse(null);
            ApExceptionEntity created = exceptions.save(
                    ApExceptionEntity.open(workspaceId, invoiceId, finding, runId, previous, now));
            events.save(ApExceptionEventEntity.byRun(workspaceId, created.getId(), "OPENED", runId, now));
            open.add(created);
            stillFound.add(created);
            opened++;
        }
        int resolved = 0;
        for (ApExceptionEntity e : open) {
            if (!stillFound.contains(e)) {
                e.resolve(runId, now);
                exceptions.save(e);
                events.save(ApExceptionEventEntity.byRun(workspaceId, e.getId(), "RESOLVED", runId, now));
                resolved++;
            }
        }
        return new Reconciled(opened, resolved, stillFound.size());
    }

    /** Effects of one run: exceptions opened, resolved, and open after the run. */
    public record Reconciled(int opened, int resolved, int openAfter) {
    }
}
