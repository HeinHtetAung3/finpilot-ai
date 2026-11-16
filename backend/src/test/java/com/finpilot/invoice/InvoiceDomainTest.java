package com.finpilot.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.invoice.domain.InvoiceDraft;
import com.finpilot.invoice.domain.InvoiceNumbers;
import com.finpilot.invoice.domain.InvoiceSource;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.invoice.domain.MatchStatus;
import com.finpilot.invoice.persistence.InvoiceEntity;

/** Invoice rules that need no database: number normalisation (BD-13), stated amounts, draft replacement. */
class InvoiceDomainTest {

    private static final Instant T0 = Instant.parse("2026-03-01T09:00:00Z");
    private final UUID workspace = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();

    @ParameterizedTest(name = "\"{0}\" → {1}")
    @CsvSource({
            "'inv-001 / 2026', INV0012026",
            "'INV0012026', INV0012026",
            "'  ab.12-c ', AB12C",
            "'001', 001",         // leading zeros are kept: 001 and 1 are different numbers
            "'Rechnung Nr. 7ä', RECHNUNGNR7"})
    void invoiceNumbersAreNormalisedForDuplicateDetection(String raw, String expected) {
        assertThat(InvoiceNumbers.normalize(raw)).isEqualTo(expected);
    }

    @Test
    void aNumberWithoutLettersOrDigitsIsRejected() {
        assertThatThrownBy(() -> InvoiceNumbers.normalize(" -/- ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void statedTotalsAreKeptAsPrintedEvenIfTheyDoNotAddUp() {
        // 3 × 10.00 = 30.00 in lines, but the supplier printed 25.00 / 5.00 / 31.00 (rule M9 reports this later).
        InvoiceEntity invoice = InvoiceEntity.createDraft(workspace, "AP-000004",
                draft("25.00", "5.00", "31.00", line("3", "10")), InvoiceSource.MANUAL, actor, T0);

        assertThat(invoice.getSubtotalAmount()).isEqualByComparingTo("25.00");
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("31.00");
        assertThat(invoice.linesTotal()).isEqualByComparingTo("30.00");
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
        assertThat(invoice.getMatchStatus()).isEqualTo(MatchStatus.NOT_RUN);
        assertThat(invoice.getRevision()).isEqualTo(1);
        assertThat(invoice.getSupplierInvoiceNumberNormalized()).isEqualTo("INV7");
    }

    @Test
    void replacingADraftReportsChangesAndIdenticalContentChangesNothing() {
        InvoiceEntity invoice = InvoiceEntity.createDraft(workspace, "AP-000004",
                draft("30.00", "0.00", "30.00", line("3", "10")), InvoiceSource.MANUAL, actor, T0);

        assertThat(invoice.replaceDraft(draft("30", "0", "30.0", line("3.000", "10.0000")), actor, T0)).isEmpty();
        assertThat(invoice.replaceDraft(draft("40.00", "0.00", "40.00", line("4", "10")), actor, T0))
                .containsKeys("subtotalAmount", "totalAmount", "lines", "linesTotal")
                .doesNotContainKey("matchStatus"); // never matched, so nothing became outdated
    }

    @Test
    void lineAmountsAreComputedNotTaken() {
        InvoiceEntity invoice = InvoiceEntity.createDraft(workspace, "AP-000004",
                draft("0.01", "0.00", "0.01", line("1", "0.005")), InvoiceSource.MANUAL, actor, T0);

        assertThat(invoice.getItems().get(0).getLineAmount()).isEqualByComparingTo("0.01"); // HALF_UP
    }

    private static InvoiceDraft.Line line(String qty, String price) {
        return new InvoiceDraft.Line(null, "Item", new BigDecimal(qty), new BigDecimal(price));
    }

    private InvoiceDraft draft(String subtotal, String tax, String total, InvoiceDraft.Line... lines) {
        return new InvoiceDraft(supplier, null, " inv-7 ", LocalDate.of(2026, 3, 1), null, CurrencyCode.EUR,
                new BigDecimal(subtotal), new BigDecimal(tax), new BigDecimal(total), " ", List.of(lines));
    }
}
