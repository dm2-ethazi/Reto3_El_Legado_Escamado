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
        assertEquals(ApiConfiguration.DEFAULT_URL + "/", ApiConfiguration.readUrl(file, ""));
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
