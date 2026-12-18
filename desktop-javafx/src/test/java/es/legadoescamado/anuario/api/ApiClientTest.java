package es.legadoescamado.anuario.api;

import com.sun.net.httpserver.HttpServer;
import es.legadoescamado.anuario.config.ApiConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientTest {
    private HttpServer server;
    private ApiConfiguration configuration;
    private final AtomicReference<String> request = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        configuration = ApiConfiguration.parse("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void callsContractRouteAsynchronouslyAndDecodesRealFields() throws Exception {
        respond(200, health(false, false));
        var health = new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS);
        assertTrue(health.available());
        assertEquals("0.1.0", health.health().version());
        assertEquals(java.time.Instant.parse("2026-12-01T10:00:00Z"), health.health().marcaTiempo());
        assertEquals("test-request", health.requestId());
        assertEquals("GET /api/v1/health application/json", request.get());
    }

    @Test
    void distinguishesDegradedServices() throws Exception {
        var client = new ApiClient();
        for (int mask = 1; mask <= 3; mask++) {
            if (mask > 1) {
                stopServer();
                startServer();
            }
            respond(503, health((mask & 1) != 0, (mask & 2) != 0));
            var result = client.checkHealth(configuration).get(6, TimeUnit.SECONDS);
            assertEquals(ApiClient.State.DEGRADED, result.state());
            assertEquals(Integer.bitCount(mask),
                    result.health().servicios().stream().filter(service -> !service.available()).count());
        }
    }

    @Test
    void timesOutAndRecoversAgainstAnotherUrl() throws Exception {
        var client = new ApiClient();
        server.createContext("/api/v1/health", exchange -> {
            try (exchange) {
                Thread.sleep(800);
                exchange.sendResponseHeaders(204, -1);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        var timeout = client.checkHealth(configuration, java.time.Duration.ofMillis(200)).get(3, TimeUnit.SECONDS);
        assertEquals(ApiClient.State.DISCONNECTED, timeout.state());
        assertTrue(timeout.detail().contains("tiempo de espera"));
        stopServer();
        startServer();
        respond(200, health(false, false));
        assertTrue(client.checkHealth(configuration).get(6, TimeUnit.SECONDS).available());
    }

    @Test
    void persistsNormalizedUrl(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var file = directory.resolve("settings/url.txt");
        assertEquals(ApiConfiguration.DEFAULT_URL, ApiConfiguration.readUrl(file, ApiConfiguration.DEFAULT_URL));
        ApiConfiguration.parse("https://example.org/gateway/api/v1///").save(file);
        assertEquals("https://example.org/gateway/", ApiConfiguration.readUrl(file, ""));
        ApiConfiguration.parse(ApiConfiguration.DEFAULT_URL).save(file);
        assertEquals(ApiConfiguration.DEFAULT_URL, ApiConfiguration.readUrl(file, ""));
    }

    @Test
    void multipartUsesArchivoAndPreservesBinaryContent(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var data = new byte[]{0, 1, (byte) 255, 13, 10, 4};
        var source = java.nio.file.Files.write(directory.resolve("test.mp4"), data);
        var received = new AtomicReference<byte[]>();
        var type = new AtomicReference<String>();
        server.createContext("/upload", exchange -> {
            try (exchange) {
                request.set(exchange.getRequestMethod());
                type.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                received.set(exchange.getRequestBody().readAllBytes());
                byte[] json = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(201, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        server.start();
        new ApiClient().upload(configuration.baseUrl().resolve("upload"), source, "video/mp4").get(5, TimeUnit.SECONDS);
        assertEquals("POST", request.get());
        assertTrue(type.get().startsWith("multipart/form-data; boundary="));
        String boundary = type.get().substring(type.get().indexOf("boundary=") + 9);
        var bytes = new String(received.get(), java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(bytes.startsWith("--" + boundary + "\r\n"));
        assertTrue(bytes.contains("name=\"archivo\""));
        int start = bytes.indexOf("\r\n\r\n") + 4;
        int end = bytes.lastIndexOf("\r\n--" + boundary + "--\r\n");
        org.junit.jupiter.api.Assertions.assertArrayEquals(data, java.util.Arrays.copyOfRange(received.get(), start, end));
    }

    @Test
    void downloadValidatesMimeAndMetadataBeforeReplacingExistingFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        byte[] content = {1, 2, 3, 4};
        var mime = new AtomicReference<>("video/mp4");
        var payload = new AtomicReference<>(content);
        server.createContext("/media", exchange -> {
            try (exchange) {
                request.set(exchange.getRequestHeaders().getFirst("Accept"));
                exchange.getResponseHeaders().set("Content-Type", mime.get());
                var body = payload.get();
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        var uri = configuration.baseUrl().resolve("media");
        var client = new ApiClient();
        var target = directory.resolve("media.mp4");
        client.download(uri, target, 8, false, "video/mp4", 4).get(5, TimeUnit.SECONDS);
        org.junit.jupiter.api.Assertions.assertArrayEquals(content, java.nio.file.Files.readAllBytes(target));
        assertEquals("video/mp4", request.get());
        mime.set("text/html");
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> client.download(uri, target, 8, true, "video/mp4", 4).get(5, TimeUnit.SECONDS));
        mime.set("video/mp4");
        payload.set(new byte[]{1, 2, 3, 4, 5});
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> client.download(uri, target, 8, true, "video/mp4", 4).get(5, TimeUnit.SECONDS));
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> client.download(uri, target, 3, true, "video/mp4", -1).get(5, TimeUnit.SECONDS));
        org.junit.jupiter.api.Assertions.assertArrayEquals(content, java.nio.file.Files.readAllBytes(target));
        try (var files = java.nio.file.Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void multimediaErrorsHaveSpecificMessages() {
        assertTrue(new ApiFailure(413, "ARCHIVO_DEMASIADO_GRANDE", "", "").userMessage().contains("tamaño"));
        assertTrue(new ApiFailure(415, "ARCHIVO_INVALIDO", "", "").userMessage().contains("formato"));
        assertTrue(new ApiFailure(422, "VIDEO_DURACION_EXCEDIDA", "", "").userMessage().contains("60 segundos"));
    }

    private static String health(boolean postgresDown, boolean basexDown) {
        return """
                {"estado":"%s","version":"0.1.0","entorno":"pruebas","marca_tiempo":"2026-12-01T10:00:00Z",
                 "servicios":[{"nombre":"postgresql","estado":"%s","latencia_ms":1.5},
                              {"nombre":"basex","estado":"%s","detalle":null}]}
                """.formatted(postgresDown || basexDown ? "degradado" : "disponible",
                postgresDown ? "no_disponible" : "disponible", basexDown ? "no_disponible" : "disponible");
    }

    @Test
    void reportsHttpErrorWithRequestReference() throws Exception {
        respond(503, "{}");
        var health = new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS);
        assertFalse(health.available());
        assertTrue(health.label().contains("503"));
        assertTrue(health.detail().contains("test-request"));
    }

    @Test
    void interpretsContractErrorWithoutExposingRawServerDetails() throws Exception {
        respond(409, """
                {"status":409,"error":"CONFLICTO_DATOS","message":"Detalle interno /srv/private",
                 "request_id":"body-request"}
                """);
        var health = new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS);
        assertFalse(health.available());
        assertTrue(health.detail().contains("conflicto"));
        assertTrue(health.detail().contains("body-request"));
        assertFalse(health.detail().contains("/srv/private"));
    }

    @Test
    void fallsBackToHeaderWhenErrorEnvelopeDisagreesWithHttpStatus() throws Exception {
        respond(503, """
                {"status":404,"error":"PERSONAJE_NO_ENCONTRADO","request_id":"wrong-reference"}
                """);
        var health = new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS);
        assertFalse(health.available());
        assertTrue(health.detail().contains("test-request"));
        assertFalse(health.detail().contains("wrong-reference"));
    }

    @Test
    void rejectsWrongResponseShape() throws Exception {
        respond(200, "[]");
        assertFalse(new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS).available());
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        respond(200, "{} trailing");
        assertFalse(new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS).available());
    }

    @Test
    void reportsDisconnection() throws Exception {
        server.stop(0);
        var health = new ApiClient().checkHealth(configuration).get(6, TimeUnit.SECONDS);
        assertFalse(health.available());
        assertEquals("API desconectada", health.label());
    }

    @Test
    void preservesGatewayPrefixAndValidatesConfiguration() {
        assertEquals("https://example.org/gateway/api/v1/health",
                ApiConfiguration.parse(" https://example.org/gateway/ ").healthUri().toString());
        assertThrows(IllegalArgumentException.class, () -> ApiConfiguration.parse("file:///tmp"));
        assertThrows(IllegalArgumentException.class, () -> ApiConfiguration.parse("https://user@example.org"));
        assertThrows(IllegalArgumentException.class, () -> ApiConfiguration.parse("https://example.org/?q=1"));
    }

    private void respond(int status, String body) {
        server.createContext("/api/v1/health", exchange -> {
            try (exchange) {
                request.set(exchange.getRequestMethod() + " " + exchange.getRequestURI()
                        + " " + exchange.getRequestHeaders().getFirst("Accept"));
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.getResponseHeaders().set("X-Request-Id", "test-request");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }
}
