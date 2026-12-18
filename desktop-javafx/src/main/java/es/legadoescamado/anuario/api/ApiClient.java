package es.legadoescamado.anuario.api;

import es.legadoescamado.anuario.AppLog;

import static es.legadoescamado.anuario.config.Texts.tr;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.legadoescamado.anuario.config.ApiConfiguration;

import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.BiFunction;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

/** Centraliza las peticiones HTTP, la lectura de respuestas y la identificación de errores de la API. */
public final class ApiClient {

    public static final class OperationTimeout extends IllegalStateException {
        OperationTimeout(boolean writing, Throwable cause) {
            super(writing ? tr("se_agoto_el_tiempo_de_espera_comprueba")
                    : tr("se_agoto_el_tiempo_de_espera_de"), cause);
        }
    }

    public static final class ConnectionFailure extends IllegalStateException {
        ConnectionFailure(Throwable cause) {
            super(tr("no_se_pudo_conectar_con_fastapi"), cause);
        }
    }

    public static final class ProtocolFailure extends IllegalStateException {
        private final String requestId;

        ProtocolFailure(String requestId, Throwable cause) {
            super(tr("fastapi_devolvio_datos_incompatibles")
                    + (requestId.isEmpty() ? "" : tr("referencia_de_peticion_2") + requestId), cause);
            this.requestId = requestId;
        }

        public String requestId() { return requestId; }
    }
    public Transfers transfers(URI base) {
        return new Transfers(http, mapper, base, Duration.ofMinutes(15));
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(ApiConfiguration.TIMEOUT)
            .build();
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    public <T> CompletableFuture<Optional<T>> read(URI uri, boolean allowNotFound,
                                                   Function<JsonNode, T> decode) {
        return read(uri, allowNotFound, (body, headers) -> decode.apply(body));
    }

    public <T> CompletableFuture<Optional<T>> read(URI uri, boolean allowNotFound,
                                                   BiFunction<JsonNode, HttpHeaders, T> decode) {
        return send(request(uri).GET().build(), 200, allowNotFound, decode);
    }

    public <T> CompletableFuture<T> writeJson(URI uri, String method, int status, JsonNode body,
                                               String etag, BiFunction<JsonNode, HttpHeaders, T> decode) {
        var builder = request(uri).header("Content-Type", "application/json");
        // El servidor FastAPI pierde el cuerpo de la petición al negociar HTTP/2 sin cifrado.
        if ("http".equalsIgnoreCase(uri.getScheme())) builder.version(HttpClient.Version.HTTP_1_1);
        // If-Match permite al servidor rechazar la escritura si la versión leída ya ha cambiado.
        if (etag != null) builder.header("If-Match", etag);
        String json = body.toString();
        return send(builder.method(method, HttpRequest.BodyPublishers.ofString(json)).build(),
                status, false, decode).thenApply(Optional::orElseThrow);
    }

    public CompletableFuture<Void> delete(URI uri) {
        return delete(uri, null);
    }

    public CompletableFuture<Void> delete(URI uri, String etag) {
        var builder = request(uri).DELETE();
        if (etag != null) builder.header("If-Match", etag);
        return send(builder.build(), 204, false, (body, headers) -> true)
                .thenApply(ignored -> null);
    }

    public CompletableFuture<Void> upload(URI uri, java.nio.file.Path file, String mime) throws java.io.IOException {
        return send(multipart(uri, file, mime), 201, false, (json, headers) -> true)
                .thenApply(ignored -> null);
    }

    private HttpRequest multipart(URI uri, java.nio.file.Path file, String mime)
            throws java.io.IOException {
        String boundary = "anuario-" + java.util.UUID.randomUUID();
        String header = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"archivo\"; filename=\"archivo\"\r\n"
                + "Content-Type: " + mime + "\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(header),
                HttpRequest.BodyPublishers.ofFile(file),
                HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
        return request(uri).timeout(Duration.ofMinutes(3)).version(HttpClient.Version.HTTP_1_1)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary).POST(body).build();
    }

    public CompletableFuture<Void> download(URI uri, java.nio.file.Path destination, long limit, boolean replace) {
        return download(uri, destination, limit, replace, null, -1);
    }

    /** Contrasta el contenido binario con sus metadatos antes de guardar la copia local. */
    public CompletableFuture<Void> download(URI uri, java.nio.file.Path destination, long limit, boolean replace,
                                            String expectedMime, long expectedBytes) {
        if (expectedBytes > limit || limit <= 0) {
            return CompletableFuture.failedFuture(new java.io.IOException("El medio supera el límite de descarga."));
        }
        var request = request(uri).setHeader("Accept", expectedMime == null ? "application/octet-stream" : expectedMime)
                .timeout(Duration.ofMinutes(3)).GET().build();
        var exchange = HttpLog.send(http, request, HttpResponse.BodyHandlers.ofInputStream());
        var stream = new java.util.concurrent.atomic.AtomicReference<java.io.InputStream>();
        var result = new CompletableFuture<Void>();
        exchange.whenCompleteAsync((response, failure) -> {
            if (failure != null) {
                result.completeExceptionally(ApiFailure.cause(failure));
                return;
            }
            java.nio.file.Path temporary = null;
            try (var input = response.body()) {
                stream.set(input);
                if (result.isDone()) return;
                if (response.statusCode() != 200) {
                    throw new ApiFailure.ResponseException(new ApiFailure(response.statusCode(), "", "",
                            ApiFailure.safeReference(response.headers().firstValue("X-Request-ID").orElse(""))));
                }
                String mime = response.headers().firstValue("Content-Type").orElse("").split(";", 2)[0].strip();
                if (expectedMime != null && !expectedMime.equalsIgnoreCase(mime)) {
                    throw new java.io.IOException("El archivo recibido no coincide con el tipo multimedia esperado.");
                }
                long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1);
                if (declared > limit) throw new java.io.IOException("El medio supera el límite de descarga.");
                if (expectedBytes > 0 && declared >= 0 && declared != expectedBytes) {
                    throw new java.io.IOException("El tamaño del archivo no coincide con sus metadatos.");
                }
                var target = destination.toAbsolutePath();
                temporary = java.nio.file.Files.createTempFile(target.getParent(), "anuario-", ".part");
                try (var output = java.nio.file.Files.newOutputStream(temporary)) {
                    byte[] buffer = new byte[64 * 1024];
                    long bytes = 0;
                    int count;
                    while (!result.isDone() && (count = input.read(buffer)) != -1) {
                        bytes += count;
                        if (bytes > limit) throw new java.io.IOException("El medio supera el límite de descarga.");
                        output.write(buffer, 0, count);
                    }
                    if (!result.isDone() && (bytes == 0 || declared >= 0 && bytes != declared
                            || expectedBytes > 0 && bytes != expectedBytes)) {
                        throw new java.io.IOException("La descarga del medio está incompleta.");
                    }
                }
                if (result.isDone()) return;
                if (replace) java.nio.file.Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                else java.nio.file.Files.move(temporary, target);
                result.complete(null);
            } catch (java.io.IOException | RuntimeException error) {
                result.completeExceptionally(error);
            } finally {
                stream.set(null);
                if (temporary != null) {
                    try { java.nio.file.Files.deleteIfExists(temporary); }
                    catch (java.io.IOException error) { AppLog.event(java.util.logging.Level.WARNING, "ApiClient", "No se pudo retirar una descarga temporal", error); }
                }
            }
        });
        result.orTimeout(3, TimeUnit.MINUTES).whenCompleteAsync((ignored, failure) -> {
            if (failure == null) return;
            exchange.cancel(true);
            var input = stream.get();
            if (input != null) {
                try { input.close(); }
                catch (java.io.IOException error) { AppLog.event(java.util.logging.Level.FINE, "ApiClient", "Error al cerrar la descarga", error); }
            }
        });
        var outward = result.copy();
        outward.whenComplete((ignored, failure) -> {
            if (ApiFailure.cause(failure) instanceof java.util.concurrent.CancellationException) result.cancel(true);
        });
        return AppLog.observe("ApiClient", "Descarga multimedia", outward);
    }

    private static HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(ApiConfiguration.TIMEOUT).header("Accept", "application/json");
    }

    private <T> CompletableFuture<Optional<T>> send(HttpRequest request, int status, boolean allowNotFound,
                                                    BiFunction<JsonNode, HttpHeaders, T> decode) {
        var exchange = HttpLog.send(http, request, HttpResponse.BodyHandlers.ofString());
        var result = exchange.orTimeout(request.timeout().orElse(ApiConfiguration.TIMEOUT).toMillis(), TimeUnit.MILLISECONDS)
                .handle((response, failure) -> {
                    if (failure != null) {
                        var cause = ApiFailure.cause(failure);
                        if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException) {
                            throw new OperationTimeout(!request.method().equals("GET"), cause);
                        }
                        if (cause instanceof java.net.ProtocolException) {
                            throw new IllegalStateException(tr("fastapi_devolvio_una_respuesta_http_incompatible"), cause);
                        }
                        throw new ConnectionFailure(cause);
                    }
                    if (response.statusCode() == 404 && allowNotFound) return Optional.<T>empty();
                    if (response.statusCode() != status) {
                        var error = ApiFailure.from(response, mapper);
                        if (response.statusCode() >= 200 && response.statusCode() < 300) {
                            throw protocolFailure(response, null);
                        }
                        throw new ApiFailure.ResponseException(error);
                    }
                    try {
                        if (status == 204) return Optional.of(decode.apply(null, response.headers()));
                        var body = mapper.readTree(response.body());
                        if (body == null || !body.isObject()) throw new IllegalArgumentException("Se esperaba un objeto JSON");
                        return Optional.of(decode.apply(body, response.headers()));
                    } catch (JsonProcessingException | IllegalArgumentException | DateTimeParseException invalid) {
                        throw protocolFailure(response, invalid);
                    }
                });
        result.whenComplete((value, failure) -> {
            // Propaga la cancelación a la petición HTTP para detener también la transferencia.
            if (result.isCancelled()) exchange.cancel(true);
        });
        return request.method().equals("GET") ? result
                : AppLog.observe("FastAPI", HttpLog.mutation(request), result);
    }

    private static ProtocolFailure protocolFailure(HttpResponse<?> response, Throwable cause) {
        String reference = ApiFailure.safeReference(response.headers().firstValue("X-Request-ID").orElse(""));
        AppLog.event(java.util.logging.Level.SEVERE, "ApiClient", "Respuesta FastAPI incompatible", cause);
        return new ProtocolFailure(reference, cause);
    }

    public CompletableFuture<HealthCheck> checkHealth(ApiConfiguration configuration) {
        return checkHealth(configuration, ApiConfiguration.TIMEOUT);
    }

    CompletableFuture<HealthCheck> checkHealth(ApiConfiguration configuration, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(configuration.healthUri())
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        return HttpLog.send(http, request, HttpResponse.BodyHandlers.ofString())
                .handle((response, failure) -> failure == null ? parse(response) : transportError(failure));
    }

    private HealthCheck parse(HttpResponse<String> response) {
        int status = response.statusCode();
        String reference = ApiFailure.safeReference(response.headers().firstValue("X-Request-ID").orElse(""));
        if (status == 200 || status == 503) {
            try {
                var health = decode(mapper.readTree(response.body()));
                boolean degraded = health.estado().equals("degradado");
                if (degraded == (status == 503)
                        && degraded == health.servicios().stream().anyMatch(service -> !service.available())) {
                    return new HealthCheck(degraded ? State.DEGRADED : State.AVAILABLE,
                            degraded ? tr("api_degradada") : tr("api_disponible_2") + health.version(),
                            "", health, reference);
                }
            } catch (JsonProcessingException | IllegalArgumentException | DateTimeParseException ignored) {
                // Un error 503 también puede usar la estructura general de errores.
            }
        }
        if (status == 200) return new HealthCheck(State.ERROR, tr("respuesta_de_salud_invalida"),
                tr("la_respuesta_no_coincide_con_el_contrato"), null, reference);
        var error = ApiFailure.from(response, mapper);
        return new HealthCheck(State.ERROR, tr("error_de_api_http") + status + ")", error.userMessage(),
                null, error.requestId());
    }

    private static HealthResponse decode(JsonNode body) {
        if (body == null || !body.isObject() || !body.path("servicios").isArray()) {
            throw new IllegalArgumentException();
        }
        String state = requiredText(body, "estado");
        if (!state.equals("disponible") && !state.equals("degradado")) throw new IllegalArgumentException();
        List<ServiceHealth> services = new ArrayList<>();
        for (var entry : body.path("servicios")) {
            String serviceState = requiredText(entry, "estado");
            if (!serviceState.equals("disponible") && !serviceState.equals("no_disponible")) {
                throw new IllegalArgumentException();
            }
            var detail = entry.path("detalle");
            var latency = entry.path("latencia_ms");
            if (!detail.isMissingNode() && !detail.isNull() && !detail.isTextual()
                    || !latency.isMissingNode() && !latency.isNull()
                    && (!latency.isNumber() || !Double.isFinite(latency.doubleValue()))) {
                throw new IllegalArgumentException();
            }
            services.add(new ServiceHealth(requiredText(entry, "nombre"), serviceState,
                    detail.isTextual() ? detail.textValue() : null, latency.isNumber() ? latency.doubleValue() : null));
        }
        if (services.isEmpty()) throw new IllegalArgumentException();
        return new HealthResponse(state, requiredText(body, "version"), requiredText(body, "entorno"),
                OffsetDateTime.parse(requiredText(body, "marca_tiempo")).toInstant(), List.copyOf(services));
    }

    private static String requiredText(JsonNode node, String key) {
        var field = node.path(key);
        if (!field.isTextual() || field.textValue().isBlank()) throw new IllegalArgumentException();
        return field.textValue();
    }

    private HealthCheck transportError(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        return switch (cause) {
            case HttpTimeoutException ignored -> new HealthCheck(State.DISCONNECTED, tr("api_desconectada"),
                    tr("se_agoto_el_tiempo_de_espera"), null, "");
            case javax.net.ssl.SSLException ignored -> new HealthCheck(State.ERROR, tr("error_de_conexion_segura"),
                    tr("comprueba_la_direccion_https_y_el_certificado"), null, "");
            case java.net.ProtocolException ignored -> new HealthCheck(State.ERROR, tr("respuesta_http_invalida"),
                    tr("comprueba_la_direccion_y_el_protocolo_del"), null, "");
            default -> new HealthCheck(State.DISCONNECTED, tr("api_desconectada"),
                    tr("no_se_pudo_establecer_la_comunicacion_con"), null, "");
        };
    }

    public enum State { AVAILABLE, DEGRADED, DISCONNECTED, ERROR }

    public record HealthResponse(String estado, String version, String entorno, Instant marcaTiempo,
                                 List<ServiceHealth> servicios) {}

    public record ServiceHealth(String nombre, String estado, String detalle, Double latenciaMs) {
        public boolean available() { return estado.equals("disponible"); }
    }

    public record HealthCheck(State state, String label, String message, HealthResponse health, String requestId) {
        public boolean available() { return state == State.AVAILABLE; }

        public String detail() {
            if (requestId.isEmpty()) return message;
            String reference = tr("referencia_de_peticion") + requestId;
            return message.isEmpty() ? reference : message + " " + reference;
        }
    }
}
