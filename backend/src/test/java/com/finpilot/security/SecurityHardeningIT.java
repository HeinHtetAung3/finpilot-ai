package com.finpilot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.DemoApiClient.DemoSession;
import com.finpilot.support.DemoApiClient.Response;

/**
 * Findings of the Phase 10 security review, each with the probe that found it: unlimited request bodies, missing
 * defensive headers, and error messages that described internals or echoed input.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class SecurityHardeningIT {

    @LocalServerPort
    private int port;

    private DemoApiClient api;
    private DemoSession session;

    @BeforeEach
    void setUp() {
        api = new DemoApiClient(port);
        session = api.startDemo();
    }

    @Test
    void aDeclaredLargeBodyIsRefusedBeforeItIsRead() {
        String body = "{\"supplierCode\":\"" + "A".repeat(300 * 1024) + "\"}";

        Response response = api.send("POST", "/api/v1/suppliers", session.token(), session.csrfToken(), body);

        assertThat(response.status()).isEqualTo(413);
        assertThat(response.jsonBody().get("code").asString()).isEqualTo("REQUEST_TOO_LARGE");
        assertThat(api.send("POST", "/api/v1/demo/sessions", null, null, body).status())
                .as("also without a session").isEqualTo(413);
    }

    @Test
    void aLargeBodyWithoutALengthStopsWhileBeingRead() throws Exception {
        byte[] body = ("{\"supplierCode\":\"" + "A".repeat(300 * 1024) + "\"}").getBytes(StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/suppliers"))
                .header("Content-Type", "application/json")
                .header("Cookie", "fp_session=" + session.token())
                .header("X-CSRF-Token", session.csrfToken())
                // An input stream of unknown length is sent chunked, without Content-Length.
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request,
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("REQUEST_TOO_LARGE");
    }

    @Test
    void ordinaryBodiesStillWork() {
        Response response = api.send("POST", "/api/v1/suppliers", session.token(), session.csrfToken(),
                "{\"supplierCode\":\"" + "x".repeat(200 * 1024) + "\"}");

        assertThat(response.status()).as("below the limit: normal validation").isEqualTo(400);
        assertThat(response.jsonBody().get("code").asString()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void apiResponsesCarryDefensiveHeaders() {
        DemoApiClient.RawResponse response = api.getRaw("/api/v1/suppliers", session.token());

        assertThat(response.header("Content-Security-Policy"))
                .isEqualTo("default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
        assertThat(response.header("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.header("Permissions-Policy")).contains("camera=()");
        assertThat(response.header("Cross-Origin-Opener-Policy")).isEqualTo("same-origin");
        assertThat(response.header("Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
        assertThat(response.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.header("X-Frame-Options")).isEqualTo("DENY");
        assertThat(api.getRaw("/api/v1/nope", null).header("Content-Security-Policy"))
                .as("also on errors").startsWith("default-src 'none'");
    }

    @Test
    void documentPreviewsKeepTheirOwnSandboxPolicy() {
        String reading = api.send("POST", "/api/v1/extractions/samples/docking-stations", session.token(),
                session.csrfToken(), null).jsonBody().get("id").asString();

        DemoApiClient.RawResponse preview = api.getRaw("/api/v1/extractions/" + reading + "/preview",
                session.token());

        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.headers().allValues("Content-Security-Policy")).singleElement().asString()
                .startsWith("sandbox");
        assertThat(preview.header("X-Frame-Options")).isEqualTo("SAMEORIGIN");
    }

    @Test
    void errorsNeitherDescribeInternalsNorEchoInput() {
        Response unknown = api.send("GET", "/api/v1/nope", session.token(), null, null);
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.jsonBody().get("detail").asString()).isEqualTo("Not found.");

        Response wrongType = api.send("GET", "/api/v1/invoices/%3Cscript%3E", session.token(), null,
                null);
        assertThat(wrongType.status()).isEqualTo(400);
        assertThat(wrongType.jsonBody().get("detail").asString()).isEqualTo("Invalid value for 'id'.");
        assertThat(wrongType.body()).doesNotContain("<script>");
    }
}
