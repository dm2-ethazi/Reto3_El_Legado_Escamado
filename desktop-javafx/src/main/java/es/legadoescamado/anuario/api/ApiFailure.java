package es.legadoescamado.anuario.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;

/** Details from the API error envelope. UI text is selected locally. */
public record ApiFailure(int status, String code, String message, String requestId) {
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
        } catch (JsonProcessingException ignored) {
            // Proxies can return errors without a JSON body.
        }
        return new ApiFailure(status, "", "", header);
    }

    public String userMessage() {
        return switch (status) {
            case 400, 422 -> "Revisa los datos introducidos.";
            case 404 -> "El recurso solicitado ya no está disponible.";
            case 409 -> "La operación entra en conflicto con los datos actuales.";
            case 500 -> "El servidor no pudo completar la operación.";
            case 502 -> "Un servicio externo no pudo responder.";
            case 503 -> "El servicio no está disponible en este momento.";
            default -> "La API devolvió una respuesta de error.";
        };
    }

    public String diagnostic() {
        String reference = safeReference(requestId);
        return reference.isEmpty() ? userMessage() : userMessage() + " Referencia de petición: " + reference;
    }

    static String safeReference(String value) {
        return value != null && value.matches("[a-zA-Z0-9_-]{1,128}") ? value : "";
    }
}
