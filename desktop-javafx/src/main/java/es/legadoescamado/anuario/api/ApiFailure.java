package es.legadoescamado.anuario.api;

import static es.legadoescamado.anuario.config.Texts.tr;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;

/** Conserva los datos del error remoto y elige el mensaje que verá el usuario según el idioma de la aplicación. */
public record ApiFailure(int status, String code, String message, String requestId) {
    public record ServiceIssue(String detail, String requestId) {}
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("nombre", "nombre"), Map.entry("casa", "casa"), Map.entry("rol", "rol"),
            Map.entry("nacimiento", "fecha de nacimiento"), Map.entry("nacionalidad", "nacionalidades"),
            Map.entry("nombre_lugar", "nombre del lugar"), Map.entry("latitud", "latitud"),
            Map.entry("longitud", "longitud"), Map.entry("q", "búsqueda"), Map.entry("especie", "especie"),
            Map.entry("page", "página"), Map.entry("size", "tamaño de página"),
            Map.entry("patronus", "Patronus"), Map.entry("varitas", "varitas"),
            Map.entry("historia", "historia"), Map.entry("archivo", "archivo"));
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
                if (header.isEmpty() && !reference.isEmpty()) {
                    es.legadoescamado.anuario.AppLog.event(java.util.logging.Level.WARNING, "FastAPI",
                            "HTTP " + status + " request_id=" + reference, null);
                }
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
            // Los servidores intermediarios pueden devolver errores sin cuerpo JSON.
        }
        return new ApiFailure(status, "", "", header);
    }

    public String userMessage() {
        return switch (status) {
            case 400 -> message != null && (message.startsWith("La cabecera If-Match") || message.startsWith("La versión indicada en If-Match"))
                    ? tr("el_servidor_rechazo_la_version_de_la")
                    : tr("el_servidor_rechazo_la_solicitud_comprueba_los");
            case 422 -> "VIDEO_DURACION_EXCEDIDA".equals(code)
                    ? tr("el_video_no_puede_superar_los_60")
                    : "DOCUMENTO_XML_INVALIDO".equals(code)
                    ? tr("el_complemento_magico_incumple_el_esquema_xsd") : validationMessage();
            case 413 -> tr("el_archivo_supera_el_tamano_maximo_admitido");
            case 415 -> tr("fastapi_rechazo_el_formato_o_el_contenido");
            case 404 -> tr("el_recurso_solicitado_ya_no_esta_disponible");
            case 409 -> tr("la_operacion_entra_en_conflicto_con_los");
            case 500 -> "ERROR_PERSISTENCIA".equals(code)
                    ? tr("fastapi_notifico_un_error_de_persistencia") : tr("el_servidor_no_pudo_completar_la_operacion");
            case 502 -> tr("un_servicio_externo_no_pudo_responder");
            case 503 -> tr("el_servicio_no_esta_disponible_en_este");
            default -> tr("la_api_devolvio_una_respuesta_de_error");
        };
    }

    private String validationMessage() {
        var fields = new LinkedHashSet<String>();
        var matches = VALIDATION_FIELD.matcher(message == null ? "" : message);
        while (matches.find()) {
            String label = FIELD_LABELS.get(matches.group(1));
            if (label != null) fields.add(label);
        }
        if (!fields.isEmpty()) return tr("revisa") + String.join(", ", fields) + ".";
        if (message != null && message.strip().equals("Petición inválida. Field required")) {
            return tr("fastapi_indica_que_falta_el_cuerpo_de");
        }
        return tr("fastapi_no_pudo_validar_los_datos_de");
    }

    public static Throwable cause(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }

    public static Optional<ServiceIssue> serviceIssue(Throwable failure) {
        return switch (cause(failure)) {
            case ApiClient.OperationTimeout ignored -> Optional.of(new ServiceIssue(tr("tiempo_de_espera_agotado"), ""));
            case ApiClient.ConnectionFailure ignored -> Optional.of(new ServiceIssue(tr("error_de_conexion_con_fastapi"), ""));
            case ResponseException response when response.failure.status == 502 || response.failure.status == 503
                    || response.failure.status == 504 -> {
                var error = response.failure;
                yield Optional.of(new ServiceIssue(error.serviceDetail(), safeReference(error.requestId)));
            }
            case null, default -> Optional.empty();
        };
    }

    private String serviceDetail() {
        if (status == 504) return tr("tiempo_de_espera_agotado_http_504");
        if ("SERVICIO_NO_DISPONIBLE".equals(code) && message != null) {
            String service = switch (message.strip()) {
                case "No se pudo conectar con PostgreSQL." -> tr("postgresql_no_disponible");
                case "No se pudo conectar con BaseX.", "BaseX rechazó las credenciales configuradas." -> tr("basex_no_disponible");
                default -> null;
            };
            if (service != null) return service;
        }
        return tr("fastapi_no_disponible_para_esta_consulta_http") + status + ").";
    }

    public String diagnostic() {
        String reference = safeReference(requestId);
        return reference.isEmpty() ? userMessage() : userMessage() + tr("referencia_de_peticion_2") + reference;
    }

    static String safeReference(String value) {
        return value != null && value.matches("[a-zA-Z0-9_-]{1,128}") ? value : "";
    }
}
