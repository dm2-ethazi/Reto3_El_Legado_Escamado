package es.legadoescamado.anuario.api;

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

public final class ApiClient {
    private static final System.Logger LOG = System.getLogger(ApiClient.class.getName());

    public static final class OperationTimeout extends IllegalStateException {
        OperationTimeout(boolean writing, Throwable cause) {
            super(writing ? "Se agotó el tiempo de espera. Comprueba si el servidor aplicó el cambio antes de volver a guardar."
                    : "Se agotó el tiempo de espera de FastAPI.", cause);
        }
    }

    public static final class ConnectionFailure extends IllegalStateException {
        ConnectionFailure(Throwable cause) {
            super("No se pudo conectar con FastAPI.", cause);
        }
    }

    public static final class ProtocolFailure extends IllegalStateException {
        private final String requestId;

        ProtocolFailure(String requestId, Throwable cause) {
            super("FastAPI devolvió datos incompatibles."
                    + (requestId.isEmpty() ? "" : " Referencia de petición: " + requestId), cause);
            this.requestId = requestId;
        }

        public String requestId() { return requestId; }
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
        // The deployed FastAPI server discards request bodies during a cleartext HTTP/2 upgrade.
        if ("http".equalsIgnoreCase(uri.getScheme())) builder.version(HttpClient.Version.HTTP_1_1);
        if (etag != null) builder.header("If-Match", etag);
        String json = body.toString();
        return send(builder.method(method, HttpRequest.BodyPublishers.ofString(json)).build(),
                status, false, decode).thenApply(Optional::orElseThrow);
    }

    public CompletableFuture<Void> delete(URI uri) {
        return send(request(uri).DELETE().build(), 204, false, (body, headers) -> true)
                .thenApply(ignored -> null);
    }

    private static HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(ApiConfiguration.TIMEOUT).header("Accept", "application/json");
    }

    private <T> CompletableFuture<Optional<T>> send(HttpRequest request, int status, boolean allowNotFound,
                                                    BiFunction<JsonNode, HttpHeaders, T> decode) {
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(ApiConfiguration.TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .handle((response, failure) -> {
                    if (failure != null) {
                        var cause = ApiFailure.cause(failure);
                        if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException) {
                            throw new OperationTimeout(!request.method().equals("GET"), cause);
                        }
                        if (cause instanceof java.net.ProtocolException) {
                            throw new IllegalStateException("FastAPI devolvió una respuesta HTTP incompatible.", cause);
                        }
                        throw new ConnectionFailure(cause);
                    }
                    if (response.statusCode() == 404 && allowNotFound) return Optional.<T>empty();
                    if (response.statusCode() != status) {
                        var error = ApiFailure.from(response, mapper);
                        LOG.log(System.Logger.Level.DEBUG, "FastAPI {0} → HTTP {1}, petición {2}",
                                request.method(), response.statusCode(), error.requestId());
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
    }

    private static ProtocolFailure protocolFailure(HttpResponse<?> response, Throwable cause) {
        String reference = ApiFailure.safeReference(response.headers().firstValue("X-Request-ID").orElse(""));
        LOG.log(System.Logger.Level.DEBUG, "Respuesta FastAPI incompatible, HTTP {0}, petición {1}",
                response.statusCode(), reference);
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
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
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
                            degraded ? "API degradada" : "API disponible · " + health.version(),
                            "", health, reference);
                }
            } catch (JsonProcessingException | IllegalArgumentException | DateTimeParseException ignored) {
                // A 503 may also carry the general error envelope.
            }
        }
        if (status == 200) return new HealthCheck(State.ERROR, "Respuesta de salud inválida",
                "La respuesta no coincide con el contrato de salud.", null, reference);
        var error = ApiFailure.from(response, mapper);
        return new HealthCheck(State.ERROR, "Error de API (HTTP " + status + ")", error.userMessage(),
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
            case HttpTimeoutException ignored -> new HealthCheck(State.DISCONNECTED, "API desconectada",
                    "Se agotó el tiempo de espera.", null, "");
            case javax.net.ssl.SSLException ignored -> new HealthCheck(State.ERROR, "Error de conexión segura",
                    "Comprueba la dirección HTTPS y el certificado del servidor.", null, "");
            case java.net.ProtocolException ignored -> new HealthCheck(State.ERROR, "Respuesta HTTP inválida",
                    "Comprueba la dirección y el protocolo del servidor.", null, "");
            default -> new HealthCheck(State.DISCONNECTED, "API desconectada",
                    "No se pudo establecer la comunicación con FastAPI.", null, "");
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
            String reference = "Referencia de petición: " + requestId;
            return message.isEmpty() ? reference : message + " " + reference;
        }
    }
}
