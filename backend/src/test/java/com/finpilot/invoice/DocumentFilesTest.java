package com.finpilot.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.finpilot.invoice.domain.DocumentFiles;

/** Upload rules without a server: magic-byte type detection and filename sanitising (security-design §10). */
class DocumentFilesTest {

    private static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            b[i] = (byte) values[i];
        }
        return b;
    }

    @Test
    void theTypeComesFromTheContentNotTheName() {
        assertThat(DocumentFiles.detectMediaType("%PDF-1.7 ...".getBytes(StandardCharsets.US_ASCII)))
                .contains("application/pdf");
        assertThat(DocumentFiles.detectMediaType(bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0)))
                .contains("image/png");
        assertThat(DocumentFiles.detectMediaType(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0))).contains("image/jpeg");
    }

    @Test
    void anythingElseIsRejectedWhateverItIsCalled() {
        assertThat(DocumentFiles.detectMediaType("<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
                .as("HTML renamed to .pdf").isEmpty();
        assertThat(DocumentFiles.detectMediaType(bytes('M', 'Z', 0x90, 0))).as("Windows executable").isEmpty();
        assertThat(DocumentFiles.detectMediaType("<svg xmlns=...>".getBytes(StandardCharsets.UTF_8)))
                .as("SVG (can carry scripts)").isEmpty();
        assertThat(DocumentFiles.detectMediaType("%PD".getBytes(StandardCharsets.US_ASCII))).as("truncated").isEmpty();
        assertThat(DocumentFiles.detectMediaType(new byte[0])).isEmpty();
        assertThat(DocumentFiles.detectMediaType(null)).isEmpty();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', value = {
            "invoice.pdf | invoice.pdf",
            "../../etc/passwd | passwd",
            "C:\\Users\\x\\scan 01.png | scan 01.png",
            "evil<script>.pdf | evil_script_.pdf",
            ".hidden.pdf | hidden.pdf",
            "a;rm -rf $HOME.pdf | a_rm -rf _HOME.pdf",
            "'   ' | document",
            "Rechnung März.pdf | Rechnung März.pdf"})
    void filenamesAreDisplayTextOnly(String original, String expected) {
        assertThat(DocumentFiles.sanitizeFilename(original)).isEqualTo(expected);
    }

    @Test
    void controlCharactersAreRemovedAndLengthIsCapped() {
        assertThat(DocumentFiles.sanitizeFilename("in\u0000voice\u202E.pdf")).isEqualTo("invoice.pdf");
        assertThat(DocumentFiles.sanitizeFilename(null)).isEqualTo("document");
        String longName = "x".repeat(300) + ".pdf";
        assertThat(DocumentFiles.sanitizeFilename(longName)).hasSize(255).endsWith(".pdf");
    }
}
