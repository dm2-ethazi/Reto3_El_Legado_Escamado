package es.legadoescamado.anuario.api;

import es.legadoescamado.anuario.AppLog;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Clasifica por ruta sin conservar la URI, los parámetros ni los identificadores de entidades. */
public final class HttpLog {
    private HttpLog() {}

    public static <T> CompletableFuture<HttpResponse<T>> send(HttpClient client, HttpRequest request,
                                                               HttpResponse.BodyHandler<T> handler) {
        long start = System.nanoTime();
        String operation = request.method() + " " + resource(request.uri().getRawPath());
        try {
            var future = client.sendAsync(request, handler);
            future.whenComplete((response, error) -> {
                if (response == null) response(operation, start, 0, null, error);
                else response(operation, start, response.statusCode(),
                        response.headers().firstValue("X-Request-ID").orElse(null), error);
            });
            return future;
        } catch (RuntimeException error) {
            response(operation, start, 0, null, error);
            throw error;
        }
    }

    public static void response(String operation, long start, int status, String id, Throwable failure) {
        long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        String reference = ApiFailure.safeReference(id);
        Level level = failure != null || status == 0 || status >= 500 ? Level.SEVERE : status >= 400 ? Level.WARNING
                : operation.startsWith("GET ") ? Level.FINE : Level.INFO;
        AppLog.event(level, "HTTP", operation + (status == 0 ? " sin respuesta" : " HTTP " + status)
                + " " + ms + " ms" + (reference.isEmpty() ? "" : " request_id=" + reference), failure);
    }

    static String mutation(HttpRequest request) {
        String action = switch (request.method()) {
            case "POST" -> "Creación";
            case "DELETE" -> "Eliminación";
            default -> "Modificación";
        };
        return action + " de " + resource(request.uri().getRawPath());
    }

    private static String resource(String path) {
        if (path.endsWith("/health")) return "salud FastAPI";
        if (path.endsWith("/openapi.json")) return "OpenAPI";
        if (path.endsWith("/exportaciones/csv")) return "exportación CSV";
        if (path.endsWith("/importaciones")) return "sincronización PotterDB";
        if (path.endsWith("/magia")) return "Magia XML";
        if (path.endsWith("/ubicacion")) return "ubicación GPS";
        if (path.contains("/multimedia")) {
            if (path.endsWith("/perfil")) return "multimedia perfil";
            if (path.endsWith("/imagenes")) return "multimedia galería";
            if (path.endsWith("/videos")) return "multimedia vídeo";
            return "multimedia";
        }
        if (path.contains("/personajes")) return "personajes";
        return "recurso gráfico";
    }
}
