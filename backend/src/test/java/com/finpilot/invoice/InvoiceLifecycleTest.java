package com.finpilot.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.invoice.persistence.InvoiceEntity;

/**
 * The invoice lifecycle (business-workflows §3) as a table: every transition is tried from every status. Exactly the
 * documented ones succeed, every other one is refused and leaves the invoice as it was.
 */
class InvoiceLifecycleTest {

    private static final Instant T0 = Instant.parse("2026-03-01T09:00:00Z");
    private static final UUID ACTOR = UUID.randomUUID();

    private enum Transition {
        EDIT, MATCH, SUBMIT, APPROVE, REJECT, REVISE, PAYMENT_READY
    }

    /** From which statuses each transition is allowed, and where it leads. */
    private static final Map<Transition, Set<InvoiceStatus>> ALLOWED_FROM = Map.of(
            Transition.EDIT, EnumSet.of(InvoiceStatus.DRAFT),
            Transition.MATCH, EnumSet.of(InvoiceStatus.DRAFT),
            Transition.SUBMIT, EnumSet.of(InvoiceStatus.DRAFT),
            Transition.APPROVE, EnumSet.of(InvoiceStatus.PENDING_APPROVAL),
            Transition.REJECT, EnumSet.of(InvoiceStatus.PENDING_APPROVAL),
            Transition.REVISE, EnumSet.of(InvoiceStatus.REJECTED),
            Transition.PAYMENT_READY, EnumSet.of(InvoiceStatus.APPROVED));

    private static final Map<Transition, InvoiceStatus> LEADS_TO = Map.of(
            Transition.EDIT, InvoiceStatus.DRAFT,
            Transition.MATCH, InvoiceStatus.DRAFT,
            Transition.SUBMIT, InvoiceStatus.PENDING_APPROVAL,
            Transition.APPROVE, InvoiceStatus.APPROVED,
            Transition.REJECT, InvoiceStatus.REJECTED,
            Transition.REVISE, InvoiceStatus.DRAFT,
            Transition.PAYMENT_READY, InvoiceStatus.PAYMENT_READY);

    @ParameterizedTest
    @EnumSource(InvoiceStatus.class)
    void onlyTheDocumentedTransitionsLeaveEachStatus(InvoiceStatus from) {
        for (Transition transition : Transition.values()) {
            InvoiceEntity invoice = inStatus(from);
            if (ALLOWED_FROM.get(transition).contains(from)) {
                apply(transition).accept(invoice);
                assertThat(invoice.getStatus()).as(transition + " from " + from).isEqualTo(LEADS_TO.get(transition));
            }
            else {
                int revision = invoice.getRevision();
                MatchStatus match = invoice.getMatchStatus();
                assertThatThrownBy(() -> apply(transition).accept(invoice)).as(transition + " from " + from)
                        .isInstanceOf(IllegalStateException.class);
                assertThat(invoice.getStatus()).as("unchanged after a refused " + transition).isEqualTo(from);
                assertThat(invoice.getRevision()).isEqualTo(revision);
                assertThat(invoice.getMatchStatus()).isEqualTo(match);
            }
        }
    }

    @Test
    void onlyAMatchedDraftCanBeSubmitted() {
        for (MatchStatus match : List.of(MatchStatus.NOT_RUN, MatchStatus.EXCEPTION, MatchStatus.OUTDATED)) {
            InvoiceEntity draft = draft();
            if (match != MatchStatus.NOT_RUN) {
                draft.recordMatchStatus(MatchStatus.EXCEPTION, T0);
            }
            if (match == MatchStatus.OUTDATED) {
                draft.replaceDraft(draftContent("200.00"), ACTOR, T0); // editing a matched draft outdates it (WF-35)
            }
            assertThat(draft.getMatchStatus()).isEqualTo(match);
            assertThatThrownBy(() -> draft.submit(ACTOR, T0)).as("submit with " + match)
                    .isInstanceOf(IllegalStateException.class);
            assertThat(draft.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
        }
    }

    @Test
    void revisingStartsTheNextRevisionWithAnOutdatedResult() {
        InvoiceEntity invoice = inStatus(InvoiceStatus.REJECTED);

        invoice.revise(ACTOR, T0);

        assertThat(invoice.getRevision()).isEqualTo(2);
        assertThat(invoice.getMatchStatus()).isEqualTo(MatchStatus.OUTDATED);
    }

    @Test
    void paymentReadyIsFinal() {
        InvoiceEntity invoice = inStatus(InvoiceStatus.PAYMENT_READY);

        for (Transition transition : Transition.values()) {
            assertThatThrownBy(() -> apply(transition).accept(invoice)).isInstanceOf(IllegalStateException.class);
        }
    }

    // --- helpers ---

    private static Consumer<InvoiceEntity> apply(Transition transition) {
        return switch (transition) {
            case EDIT -> invoice -> invoice.replaceDraft(draftContent("150.00"), ACTOR, T0);
            case MATCH -> invoice -> invoice.recordMatchStatus(MatchStatus.MATCHED, T0);
            case SUBMIT -> invoice -> {
                if (invoice.getStatus() == InvoiceStatus.DRAFT) {
                    invoice.recordMatchStatus(MatchStatus.MATCHED, T0); // submission runs matching first
                }
                invoice.submit(ACTOR, T0);
            };
            case APPROVE -> invoice -> invoice.recordDecision(true, ACTOR, T0);
            case REJECT -> invoice -> invoice.recordDecision(false, ACTOR, T0);
            case REVISE -> invoice -> invoice.revise(ACTOR, T0);
            case PAYMENT_READY -> invoice -> invoice.markPaymentReady(ACTOR, T0);
        };
    }

    /** An invoice brought to the status through the real transitions. */
    private static InvoiceEntity inStatus(InvoiceStatus status) {
        InvoiceEntity invoice = draft();
        if (status == InvoiceStatus.DRAFT) {
            return invoice;
        }
        invoice.recordMatchStatus(MatchStatus.MATCHED, T0);
        invoice.submit(ACTOR, T0);
        switch (status) {
            case PENDING_APPROVAL -> {
            }
            case APPROVED -> invoice.recordDecision(true, ACTOR, T0);
            case REJECTED -> invoice.recordDecision(false, ACTOR, T0);
            case PAYMENT_READY -> {
                invoice.recordDecision(true, ACTOR, T0);
                invoice.markPaymentReady(ACTOR, T0);
            }
            default -> throw new IllegalArgumentException(status.name());
        }
        assertThat(invoice.getStatus()).isEqualTo(status);
        return invoice;
    }

    private static InvoiceEntity draft() {
        return InvoiceEntity.createDraft(UUID.randomUUID(), "AP-000009", draftContent("100.00"), InvoiceSource.MANUAL,
                ACTOR, T0);
    }

    private static InvoiceDraft draftContent(String amount) {
        BigDecimal value = new BigDecimal(amount);
        return new InvoiceDraft(UUID.randomUUID(), null, "INV-1", LocalDate.of(2026, 3, 1), null, CurrencyCode.EUR,
                value, BigDecimal.ZERO, value, null,
                List.of(new InvoiceDraft.Line(null, "Item", BigDecimal.ONE, value)));
    }
}
