package com.finpilot.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;

/**
 * The React app served by Spring Boot (Phase 11), with the tiny test copy in {@code src/test/resources/static}: pages
 * and client routes get {@code index.html} with the app's security policy, assets are cached, and nothing under
 * {@code /api} or {@code /actuator} ever falls back to the app.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class SinglePageAppIT {

    private static final String APP_TITLE = "<title>FinPilot test app</title>";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void theStartPageAndEveryClientRouteAreTheAppWithItsOwnPolicyAndNoCaching() throws Exception {
        for (String path : new String[] {"/", "/app", "/app/invoices/0b7f3a9e-1c2d-4e5f-8a9b-0c1d2e3f4a5b",
                "/system-status"}) {
            HttpResponse<String> response = get(path);

            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertThat(response.body()).as(path).contains(APP_TITLE);
            assertThat(header(response, "Content-Type")).as(path).startsWith("text/html");
            assertThat(header(response, "Cache-Control")).as(path).contains("no-cache");
            String csp = header(response, "Content-Security-Policy");
            assertThat(csp).as(path).contains("script-src 'self'").contains("frame-ancestors 'none'")
                    .doesNotContain("'unsafe-eval'").doesNotContain("script-src 'self' 'unsafe-inline'");
            assertThat(header(response, "X-Frame-Options")).as(path).isEqualTo("DENY");
        }
    }

    @Test
    void hashedAssetsAreCachedAndRealFilesAreServed() throws Exception {
        HttpResponse<String> asset = get("/assets/app-test1234.js");
        assertThat(asset.statusCode()).isEqualTo(200);
        assertThat(asset.body()).contains("test asset");
        assertThat(header(asset, "Cache-Control")).contains("max-age=31536000").contains("immutable");

        assertThat(get("/favicon.svg").statusCode()).isEqualTo(200);
    }

    @Test
    void aMissingFileIsANotFoundNotTheApp() throws Exception {
        for (String path : new String[] {"/favicon.ico", "/assets/app-old.js", "/robots.txt"}) {
            HttpResponse<String> response = get(path);
            assertThat(response.statusCode()).as(path).isEqualTo(404);
            assertThat(response.body()).as(path).doesNotContain(APP_TITLE);
        }
    }

    @Test
    void theApiAndActuatorNeverFallBackToTheApp() throws Exception {
        HttpResponse<String> anonymous = get("/api/v1/no-such-thing");
        assertThat(anonymous.statusCode()).isIn(401, 403);
        assertThat(anonymous.body()).doesNotContain(APP_TITLE);
        assertThat(header(anonymous, "Content-Security-Policy")).startsWith("default-src 'none'");

        DemoApiClient api = new DemoApiClient(port);
        var session = api.startDemo();
        DemoApiClient.Response unknown = api.send("GET", "/api/v1/no-such-thing", session.token(), null, null);
        assertThat(unknown.status()).as(unknown.body()).isEqualTo(404);
        assertThat(unknown.body()).contains("NOT_FOUND").doesNotContain(APP_TITLE);

        HttpResponse<String> actuator = get("/actuator/env");
        assertThat(actuator.statusCode()).isIn(401, 403, 404);
        assertThat(actuator.body()).doesNotContain(APP_TITLE);
    }

    @Test
    void appPagesAreReadOnly() throws Exception {
        HttpResponse<String> post = http.send(HttpRequest.newBuilder(uri("/app"))
                .POST(HttpRequest.BodyPublishers.ofString("x")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(post.statusCode()).isIn(401, 403);
        assertThat(post.body()).doesNotContain(APP_TITLE);
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse("");
    }
}
