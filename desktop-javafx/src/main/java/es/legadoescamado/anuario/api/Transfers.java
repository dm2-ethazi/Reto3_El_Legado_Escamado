package es.legadoescamado.anuario.api;

import es.legadoescamado.anuario.AppLog;

import static es.legadoescamado.anuario.config.Texts.tr;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.io.IOException;

/** Gestiona las operaciones por lotes de la API y la descarga de archivos CSV. */
public record Transfers(HttpClient http, ObjectMapper mapper, URI base, Duration timeout) {
    public record Batch(UUID id, String origen, String estado, Long secuencia, int paginas, int registros,
                        int aceptados, int rechazados, String huella_paginas, String huella_csv,
                        String huella_xml, String huella_binario, String ruta_binario, String detalle,
                        String iniciado_en, String confirmado_en) {}

    public record Routes(boolean csv, boolean post) {}

    private HttpRequest.Builder request(String path) {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(30));
        if ("http".equalsIgnoreCase(base.getScheme())) request.version(HttpClient.Version.HTTP_1_1);
        return request;
    }

    public CompletableFuture<Routes> routes() {
        return HttpLog.send(http, request("openapi.json").GET().build(), HttpResponse.BodyHandlers.ofByteArray())
                .thenApplyAsync(response -> {
                    try {
                        if (response.statusCode() != 200) throw new IOException();
                        var paths = mapper.readTree(response.body()).required("paths");
                        return new Routes(paths.path("/api/v1/exportaciones/csv").has("get"),
                                paths.path("/api/v1/importaciones").has("post"));
                    } catch (IOException e) { throw new CompletionException(e); }
                });
    }

    public CompletableFuture<Batch> start() {
        var post = request("api/v1/importaciones").timeout(timeout)
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        var task = HttpLog.send(http, post, HttpResponse.BodyHandlers.ofByteArray()).thenApplyAsync(response -> {
            if (response.statusCode() != 201) throw new ImportError(response.statusCode());
            try {
                var node = mapper.readTree(response.body());
                for (String key : new String[]{"paginas","registros","aceptados","rechazados"}) {
                    if (!node.path(key).isIntegralNumber() || !node.path(key).canConvertToInt()
                            || node.path(key).asInt() < 0)
                        throw new IOException();
                }
                var batch = mapper.treeToValue(node, Batch.class);
                if (batch.id == null || batch.origen == null || batch.estado == null) throw new IOException();
                return batch;
            } catch (IOException e) { throw new CompletionException(e); }
        });
        return AppLog.observe("Transfers", "Sincronización PotterDB, recepción del lote", task);
    }

    public static class ImportError extends RuntimeException {
        ImportError(int status) {
            super("HTTP " + status + " · " + switch (status) {
                case 409 -> tr("ya_existe_una_importacion_activa");
                case 422 -> tr("parametros_de_importacion_no_validos");
                case 500 -> tr("error_interno_o_de_firma_del_servidor");
                case 502 -> tr("potterdb_no_esta_disponible");
                case 503 -> tr("postgresql_o_basex_no_disponibles");
                default -> tr("respuesta_inesperada_verifica_el_resultado_antes_de");
            });
        }
    }

    public CompletableFuture<Path> csv(Path target, boolean replace) {
        var get = request("api/v1/exportaciones/csv").GET().build();
        var task = HttpLog.send(http, get, HttpResponse.BodyHandlers.ofByteArray()).thenApplyAsync(response -> {
            if (response.statusCode() != 200)
                throw new IllegalStateException("Error HTTP " + response.statusCode());
            try {
                byte[] bytes = response.body();
                var header = "id,nombre,casa,rol,descripcion";
                if (!java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                        .replaceFirst("^\uFEFF", "").lines().findFirst().orElse("").equals(header))
                    throw new IOException();
                var tmp = Files.createTempFile(target.toAbsolutePath().getParent(), ".anuario-", ".tmp");
                try {
                    Files.write(tmp, bytes);
                    return replace ? Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                            : Files.move(tmp, target);
                } finally { Files.deleteIfExists(tmp); }
            } catch (IOException e) { throw new CompletionException(e); }
        });
        return AppLog.observe("Transfers", "Exportación CSV", task);
    }
}
