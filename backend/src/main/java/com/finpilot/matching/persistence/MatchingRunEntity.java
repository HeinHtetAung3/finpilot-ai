package com.finpilot.matching.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import com.finpilot.matching.domain.MatchingResult;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * One immutable matching run (WF-60): what was checked (rule version, tolerance, invoice revision and version), when,
 * by whom, the per-line comparison snapshot and the discrepancies. Never updated; deleted only with its draft or
 * workspace.
 */
@Entity
@Immutable
@Table(name = "matching_runs")
public class MatchingRunEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "run_number", nullable = false, updatable = false)
    private int runNumber;

    @Column(name = "rule_version", nullable = false, updatable = false)
    private int ruleVersion;

    @Column(name = "price_tolerance_percent", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal priceTolerancePercent;

    @Column(name = "invoice_revision", nullable = false, updatable = false)
    private int invoiceRevision;

    @Column(name = "invoice_version", nullable = false, updatable = false)
    private long invoiceVersion;

    @Column(name = "trigger", nullable = false, updatable = false, length = 20)
    private String trigger;

    @Column(name = "outcome", nullable = false, updatable = false, length = 20)
    private String outcome;

    @Column(name = "checked_at", nullable = false, updatable = false)
    private Instant checkedAt;

    @Column(name = "initiated_by_actor_id", updatable = false)
    private UUID initiatedByActorId;

    @OneToMany(mappedBy = "run", cascade = CascadeType.PERSIST)
    @OrderBy("invoiceLineNumber ASC")
    private List<MatchingLineResultEntity> lines = new ArrayList<>();

    @OneToMany(mappedBy = "run", cascade = CascadeType.PERSIST)
    private List<MatchingDiscrepancyEntity> discrepancies = new ArrayList<>();

    @Transient
    private boolean isNew = true;

    protected MatchingRunEntity() {
    }

    /** Builds the run and its children from an engine result (discrepancies keep the engine's order). */
    public static MatchingRunEntity record(UUID workspaceId, UUID invoiceId, int runNumber, int ruleVersion,
            BigDecimal tolerance, int invoiceRevision, long invoiceVersion, String trigger, MatchingResult result,
            UUID actorId, Instant now) {
        MatchingRunEntity run = new MatchingRunEntity();
        run.id = UUID.randomUUID();
        run.workspaceId = workspaceId;
        run.invoiceId = invoiceId;
        run.runNumber = runNumber;
        run.ruleVersion = ruleVersion;
        run.priceTolerancePercent = tolerance;
        run.invoiceRevision = invoiceRevision;
        run.invoiceVersion = invoiceVersion;
        run.trigger = trigger;
        run.outcome = result.matched() ? "MATCHED" : "EXCEPTION";
        run.checkedAt = now;
        run.initiatedByActorId = actorId;
        Map<Integer, MatchingLineResultEntity> byLine = new HashMap<>();
        for (MatchingResult.LineResult line : result.lines()) {
            MatchingLineResultEntity entity = new MatchingLineResultEntity(run, line);
            run.lines.add(entity);
            byLine.put(line.invoiceLineNumber(), entity);
        }
        int position = 0;
        for (MatchingResult.Discrepancy d : result.discrepancies()) {
            run.discrepancies.add(new MatchingDiscrepancyEntity(run,
                    d.invoiceLineNumber() == null ? null : byLine.get(d.invoiceLineNumber()), d, position++));
        }
        return run;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markStored() {
        isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public int getRunNumber() {
        return runNumber;
    }

    public int getRuleVersion() {
        return ruleVersion;
    }

    public BigDecimal getPriceTolerancePercent() {
        return priceTolerancePercent;
    }

    public int getInvoiceRevision() {
        return invoiceRevision;
    }

    public long getInvoiceVersion() {
        return invoiceVersion;
    }

    public String getTrigger() {
        return trigger;
    }

    public String getOutcome() {
        return outcome;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }

    public UUID getInitiatedByActorId() {
        return initiatedByActorId;
    }

    public List<MatchingLineResultEntity> getLines() {
        return List.copyOf(lines);
    }

    /** In the engine's rule order (header rules first, then lines, then totals and duplicates). */
    public List<MatchingDiscrepancyEntity> getDiscrepancies() {
        return discrepancies.stream()
                .sorted(java.util.Comparator.comparingInt(MatchingDiscrepancyEntity::position))
                .toList();
    }
}
