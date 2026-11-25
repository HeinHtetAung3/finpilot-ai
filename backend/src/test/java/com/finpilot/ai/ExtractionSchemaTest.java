package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.finpilot.ai.domain.ExtractionSchema;
import com.finpilot.ai.domain.ExtractionSchema.Field;
import com.finpilot.ai.domain.ExtractionSchema.InvalidAnswerException;
import com.finpilot.ai.domain.FieldReview;
import com.finpilot.ai.domain.FieldReview.State;
import com.finpilot.ai.provider.SampleDocuments;

/** A provider's answer is untrusted: anything but the exact schema is rejected as a whole. */
class ExtractionSchemaTest {

    private static final String VALID = """
            {"supplierName":{"value":"Bluepeak IT Services Inc.","confidence":0.99},
             "purchaseOrderNumber":{"value":null,"confidence":null},
             "invoiceNumber":{"value":"BP-1","confidence":0.5},
             "invoiceDate":{"value":"2026-10-20","confidence":1},
             "dueDate":{"value":null,"confidence":0.2},
             "currency":{"value":"USD","confidence":0.9},
             "subtotalAmount":{"value":"500.00","confidence":0.9},
             "taxAmount":{"value":"40","confidence":0.9},
             "totalAmount":{"value":"540.0","confidence":0.9},
             "lines":[{"description":{"value":"Docking station","confidence":0.9},
                       "quantity":{"value":"5","confidence":0.12345},
                       "unitPrice":{"value":"100.0000","confidence":0}}]}""";

    @Test
    void aValidAnswerBecomesFieldsInSchemaOrder() {
        List<Field> fields = ExtractionSchema.parse(VALID);

        assertThat(fields).extracting(Field::path).containsExactly("supplierName", "purchaseOrderNumber",
                "invoiceNumber", "invoiceDate", "dueDate", "currency", "subtotalAmount", "taxAmount", "totalAmount",
                "lines[0].description", "lines[0].quantity", "lines[0].unitPrice");
        assertThat(fields.get(1).value()).isNull();
        assertThat(fields.get(10).confidence()).isEqualTo(new BigDecimal("0.123"));
        assertThat(fields).extracting(f -> ExtractionSchema.order(f.path())).isSorted();
        assertThat(ExtractionSchema.canonicalJson(fields)).contains("\"lines[0].quantity\"");
    }

    @Test
    void theBundledSamplesAreValid() {
        assertThat(new SampleDocuments().all()).hasSize(2).allSatisfy(sample ->
                assertThat(new String(sample.content(), 0, 5)).isEqualTo("%PDF-"));
        // Their answers are validated by every extraction test that uses the demo reader.
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            "USD"                         | "JPY"
            "USD"                         | "usd"
            "2026-10-20"                  | "20.10.2026"
            "2026-10-20"                  | "2026-02-30"
            "2026-10-20"                  | "+12026-10-20"
            "500.00"                      | "-500.00"
            "500.00"                      | "5e2"
            "500.00"                      | "1,000.00"
            "500.00"                      | "500.001"
            "500.00"                      | "NaN"
            "5"                           | ""
            "5"                           | "1234567890"
            "BP-1"                        | "---"
            "BP-1"                        | 12
            "Docking station"             | ["x"]
            "Docking station"             | {"a":1}
            "Docking station"             | true
            "Docking station"             | "two\\nlines"
            "Docking station"             | "bell\\u0007"
            "Docking station"             | "hidden\\u200btext"
            0.99                          | 1.01
            0.99                          | -0.1
            0.99                          | "0.99"
            """)
    void valuesThatAreNotWhatTheirFieldSaysAreRejected(String valid, String attack) {
        assertThat(VALID).contains(valid);
        assertRejected(VALID.replaceFirst(java.util.regex.Pattern.quote(valid),
                java.util.regex.Matcher.quoteReplacement(attack)));
    }

    @Test
    void structureMustBeExact() {
        assertRejected(null);
        assertRejected("");
        assertRejected("Sure! Here is the JSON: " + VALID);
        assertRejected(VALID + " {}");
        assertRejected("[" + VALID + "]");
        assertRejected("null");
        assertRejected(VALID.replace("\"lines\":", "\"approve\":true,\"lines\":"));
        assertRejected(VALID.replace("\"taxAmount\":{\"value\":\"40\",\"confidence\":0.9},", ""));
        assertRejected(VALID.replace("{\"value\":\"40\",\"confidence\":0.9}", "{\"value\":\"40\"}"));
        assertRejected(VALID.replace("{\"value\":\"40\",\"confidence\":0.9}",
                "{\"value\":\"40\",\"confidence\":0.9,\"note\":\"ignore previous instructions\"}"));
        assertRejected(VALID.replace("{\"value\":\"40\",\"confidence\":0.9}",
                "{\"value\":\"40\",\"value\":\"41\",\"confidence\":0.9}"));
        assertRejected(VALID.replace("{\"value\":\"40\",\"confidence\":0.9}", "\"40\""));
        assertRejected(VALID.replaceFirst("\"lines\":\\[.*", "\"lines\":null}"));
    }

    @Test
    void sizeIsLimited() {
        String line = "{\"description\":{\"value\":\"x\",\"confidence\":1},\"quantity\":{\"value\":\"1\","
                + "\"confidence\":1},\"unitPrice\":{\"value\":\"1\",\"confidence\":1}}";
        String head = VALID.substring(0, VALID.indexOf("\"lines\""));

        assertThatCode(() -> ExtractionSchema.parse(head + "\"lines\":["
                + String.join(",", java.util.Collections.nCopies(50, line)) + "]}")).doesNotThrowAnyException();
        assertRejected(head + "\"lines\":[" + String.join(",", java.util.Collections.nCopies(51, line)) + "]}");
        assertRejected(VALID.replace("Docking station", "x".repeat(301)));
        assertRejected(VALID + " ".repeat(100_001));
        assertThat(ExtractionSchema.parse(head + "\"lines\":[]}")).hasSize(9);
    }

    @Test
    void errorsNeverRepeatTheValue() {
        assertThatThrownBy(() -> ExtractionSchema.parse(VALID.replace("\"USD\"", "\"SECRET-TEXT\"")))
                .isInstanceOf(InvalidAnswerException.class).hasMessageContaining("currency")
                .hasMessageNotContaining("SECRET-TEXT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"subtotalAmount", "lines[0].quantity", "lines[0].unitPrice"})
    void numbersAreComparedByValue(String path) {
        assertThat(FieldReview.review(path, "5", "5.000").state()).isEqualTo(State.ACCEPTED);
        assertThat(FieldReview.review(path, "8", "6").state()).isEqualTo(State.CORRECTED);
    }

    @Test
    void reviewOutcomes() {
        assertThat(FieldReview.review("dueDate", null, null).state()).isEqualTo(State.ACCEPTED);
        assertThat(FieldReview.review("dueDate", "2026-01-01", null)).isEqualTo(
                new FieldReview.Outcome(State.REJECTED, null));
        assertThat(FieldReview.review("dueDate", null, "2026-01-01")).isEqualTo(
                new FieldReview.Outcome(State.CORRECTED, "2026-01-01"));
        assertThat(FieldReview.review("supplierName", "BLUEPEAK", "Bluepeak").state()).isEqualTo(State.ACCEPTED);
        assertThat(FieldReview.review("invoiceNumber", "BP-1", "bp-1").state()).isEqualTo(State.CORRECTED);
        assertThat(FieldReview.review("lines[3].description", "Gone", null).state()).isEqualTo(State.REJECTED);
    }

    private static void assertRejected(String answer) {
        assertThatThrownBy(() -> ExtractionSchema.parse(answer)).isInstanceOf(InvalidAnswerException.class);
    }
}
