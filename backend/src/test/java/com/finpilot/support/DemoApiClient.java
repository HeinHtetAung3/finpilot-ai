package com.finpilot.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tiny real-HTTP client for integration tests. Cookies and CSRF headers are handled <b>explicitly</b> (no
 * cookie jar), so each test states exactly which credentials a request carries.
 */
public class DemoApiClient {

    private static final Pattern SESSION_COOKIE = Pattern.compile("fp_session=([^;]*)");

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String baseUrl;

    public DemoApiClient(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    /** Starts a new demo and returns its credentials. */
    public DemoSession startDemo() {
        Response response = send("POST", "/api/v1/demo/sessions", null, null, null);
        if (response.status() != 201) {
            throw new IllegalStateException("Expected 201 but got " + response.status() + ": " + response.body());
        }
        return DemoSession.from(response);
    }

    public Response send(String method, String path, String sessionToken, String csrfToken, String jsonBody) {
        return send(method, path, sessionToken, csrfToken, jsonBody, Map.of());
    }

    /** Same, with extra request headers (e.g. {@code Idempotency-Key}). */
    public Response send(String method, String path, String sessionToken, String csrfToken, String jsonBody,
            Map<String, String> headers) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .method(method, jsonBody == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(jsonBody));
        if (jsonBody != null) {
            builder.header("Content-Type", "application/json");
        }
        if (sessionToken != null) {
            builder.header("Cookie", "fp_session=" + sessionToken);
        }
        if (csrfToken != null) {
            builder.header("X-CSRF-Token", csrfToken);
        }
        headers.forEach(builder::header);
        try {
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(),
                    response.headers().firstValue("Set-Cookie"), json);
        }
        catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    /**
     * A multipart/form-data upload with one file part named {@code file}, like a browser {@code FormData} upload.
     * {@code partContentType} is what the client <em>claims</em>; the server must not trust it.
     */
    public Response upload(String path, String sessionToken, String csrfToken, String filename,
            String partContentType, byte[] content) {
        String boundary = "----finpilot-test-" + java.util.UUID.randomUUID();
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + filename + "\"\r\nContent-Type: " + partContentType + "\r\n\r\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] body = new byte[head.length + content.length + tail.length];
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(content, 0, body, head.length, content.length);
        System.arraycopy(tail, 0, body, head.length + content.length, tail.length);

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary);
        if (sessionToken != null) {
            builder.header("Cookie", "fp_session=" + sessionToken);
        }
        if (csrfToken != null) {
            builder.header("X-CSRF-Token", csrfToken);
        }
        try {
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(), response.headers().firstValue("Set-Cookie"),
                    json);
        }
        catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    /** GET returning raw bytes and all headers (downloads, previews). */
    public RawResponse getRaw(String path, String sessionToken) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET();
        if (sessionToken != null) {
            builder.header("Cookie", "fp_session=" + sessionToken);
        }
        try {
            HttpResponse<byte[]> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            return new RawResponse(response.statusCode(), response.headers(), response.body());
        }
        catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    public record RawResponse(int status, java.net.http.HttpHeaders headers, byte[] body) {

        public String header(String name) {
            return headers.firstValue(name).orElse(null);
        }
    }

    public record Response(int status, String body, Optional<String> setCookie, JsonMapper json) {

        public JsonNode jsonBody() {
            return json.readTree(body);
        }

        /** The session token from Set-Cookie (empty string when the cookie is being cleared). */
        public Optional<String> sessionToken() {
            return setCookie.map(SESSION_COOKIE::matcher).filter(Matcher::find).map(m -> m.group(1));
        }
    }

    /** Credentials a browser would hold: the HttpOnly cookie value and the in-memory CSRF token. */
    public record DemoSession(String token, String csrfToken, JsonNode body) {

        public static DemoSession from(Response response) {
            JsonNode body = response.jsonBody();
            return new DemoSession(response.sessionToken().orElseThrow(), body.get("csrfToken").asString(), body);
        }

        public String actorIdWithTitle(String title) {
            for (JsonNode actor : body.get("availableActors")) {
                if (title.equals(actor.get("title").asString())) {
                    return actor.get("id").asString();
                }
            }
            throw new IllegalArgumentException("No actor titled " + title);
        }
    }
}
