package es.legadoescamado.anuario.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;

/** Details from the API error envelope. UI text is selected locally. */
public record ApiFailure(int status, String code, String message, String requestId) {
    public record ServiceIssue(String detail, String requestId) {}
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("nombre", "nombre"), Map.entry("casa", "casa"), Map.entry("rol", "rol"),
            Map.entry("nacimiento", "fecha de nacimiento"), Map.entry("nacionalidad", "nacionalidades"),
            Map.entry("nombre_lugar", "nombre del lugar"), Map.entry("latitud", "latitud"),
            Map.entry("longitud", "longitud"), Map.entry("q", "búsqueda"), Map.entry("especie", "especie"),
            Map.entry("page", "página"), Map.entry("size", "tamaño de página"));
    private static final Pattern VALIDATION_FIELD =
            Pattern.compile("(?:^|Petición inválida\\. |; )(?:ubicacion_muggle\\.)?(\\w+)(?:\\.\\d+)?:");

    public static final class ResponseException extends RuntimeException {
        private final ApiFailure failure;

        public ResponseException(ApiFailure failure) {
            super(failure.userMessage());
            this.failure = failure;
        }

        public ApiFailure failure() { return failure; }
    }

    static ApiFailure from(HttpResponse<String> response, ObjectMapper mapper) {
        int status = response.statusCode();
        String header = safeReference(response.headers().firstValue("x-request-id").orElse(""));
        try {
            var body = mapper.readTree(response.body());
            if (body != null && body.isObject() && body.path("status").isIntegralNumber()
                    && body.path("status").intValue() == status) {
                String reference = safeReference(body.path("request_id").asText(""));
                return new ApiFailure(status, body.path("error").asText(""), body.path("message").asText(""),
                        reference.isEmpty() ? header : reference);
            }
            if (status == 422 && body != null && body.path("detail").isArray()) {
                var fields = new LinkedHashSet<String>();
                for (var entry : body.path("detail")) {
                    for (var part : entry.path("loc")) {
                        if (FIELD_LABELS.containsKey(part.asText())) fields.add(part.asText());
                    }
                }
                String validationFields = fields.stream().map(field -> field + ":")
                        .collect(java.util.stream.Collectors.joining("; "));
                return new ApiFailure(status, "ERROR_VALIDACION", validationFields, header);
            }
        } catch (JsonProcessingException ignored) {
            // Proxies can return errors without a JSON body.
        }
        return new ApiFailure(status, "", "", header);
    }

    public String userMessage() {
        return switch (status) {
            case 400 -> message != null && (message.startsWith("La cabecera If-Match") || message.startsWith("La versión indicada en If-Match"))
                    ? "El servidor rechazó la versión de la ficha. Vuelve a consultar el miembro."
                    : "El servidor rechazó la solicitud. Comprueba los datos y vuelve a intentarlo.";
            case 422 -> validationMessage();
            case 404 -> "El recurso solicitado ya no está disponible.";
            case 409 -> "La operación entra en conflicto con los datos actuales.";
            case 500 -> "El servidor no pudo completar la operación.";
            case 502 -> "Un servicio externo no pudo responder.";
            case 503 -> "El servicio no está disponible en este momento.";
            default -> "La API devolvió una respuesta de error.";
        };
    }

    private String validationMessage() {
        var fields = new LinkedHashSet<String>();
        var matches = VALIDATION_FIELD.matcher(message == null ? "" : message);
        while (matches.find()) {
            String label = FIELD_LABELS.get(matches.group(1));
            if (label != null) fields.add(label);
        }
        if (!fields.isEmpty()) return "Revisa " + String.join(", ", fields) + ".";
        if (message != null && message.strip().equals("Petición inválida. Field required")) {
            return "FastAPI indica que falta el cuerpo de la solicitud.";
        }
        return "FastAPI no pudo validar los datos de la solicitud.";
    }

    public static Throwable cause(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }

    public static Optional<ServiceIssue> serviceIssue(Throwable failure) {
        return switch (cause(failure)) {
            case ApiClient.OperationTimeout ignored -> Optional.of(new ServiceIssue("Tiempo de espera agotado.", ""));
            case ApiClient.ConnectionFailure ignored -> Optional.of(new ServiceIssue("Error de conexión con FastAPI.", ""));
            case ResponseException response when response.failure.status == 502 || response.failure.status == 503
                    || response.failure.status == 504 -> {
                var error = response.failure;
                yield Optional.of(new ServiceIssue(error.serviceDetail(), safeReference(error.requestId)));
            }
            case null, default -> Optional.empty();
        };
    }

    private String serviceDetail() {
        if (status == 504) return "Tiempo de espera agotado (HTTP 504).";
        if ("SERVICIO_NO_DISPONIBLE".equals(code) && message != null) {
            String service = switch (message.strip()) {
                case "No se pudo conectar con PostgreSQL." -> "PostgreSQL no disponible.";
                case "No se pudo conectar con BaseX.", "BaseX rechazó las credenciales configuradas." -> "BaseX no disponible.";
                default -> null;
            };
            if (service != null) return service;
        }
        return "FastAPI no disponible para esta consulta (HTTP " + status + ").";
    }

    public String diagnostic() {
        String reference = safeReference(requestId);
        return reference.isEmpty() ? userMessage() : userMessage() + " Referencia de petición: " + reference;
    }

    static String safeReference(String value) {
        return value != null && value.matches("[a-zA-Z0-9_-]{1,128}") ? value : "";
    }
}
