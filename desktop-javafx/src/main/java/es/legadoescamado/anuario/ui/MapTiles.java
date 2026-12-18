package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.api.HttpLog;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Properties;
import java.util.regex.Pattern;

/** Descarga y guarda las teselas del mapa para reutilizarlas y comprobar su vigencia con el servidor. */
final class MapTiles {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private static final Pattern MAX_AGE = Pattern.compile("(?:^|,)\\s*max-age=(\\d+)");
    private static final ConcurrentHashMap<Tile, CompletableFuture<byte[]>> IN_FLIGHT = new ConcurrentHashMap<>();

    record Tile(int zoom, int x, int y) {
        String path() { return zoom + "/" + x + "/" + y + ".png"; }
    }

    private record Cached(byte[] bytes, boolean fresh, Properties headers) {}

    static CompletableFuture<byte[]> get(Tile tile) {
        var result = IN_FLIGHT.computeIfAbsent(tile, key -> CompletableFuture
                .supplyAsync(() -> read(key)).thenCompose(cached -> cached != null && cached.fresh()
                        ? CompletableFuture.completedFuture(cached.bytes()) : fetch(key, cached)));
        result.whenComplete((data, error) -> IN_FLIGHT.remove(tile, result));
        return result;
    }

    private static Path file(Tile tile) {
        return Path.of(System.getProperty("anuario.map.cache", "datos-locales/map-cache"), tile.path());
    }

    private static Path metadata(Path file) { return file.resolveSibling(file.getFileName() + ".properties"); }

    private static Cached read(Tile tile) {
        Path file = file(tile);
        try {
            byte[] bytes = Files.readAllBytes(file);
            var headers = new Properties();
            if (Files.exists(metadata(file))) {
                try (var input = Files.newInputStream(metadata(file))) { headers.load(input); }
            }
            return new Cached(bytes, Files.getLastModifiedTime(file).toInstant().isAfter(Instant.now()), headers);
        } catch (IOException ignored) {
            // La entrada de caché no existe o no se puede leer.
        }
        return null;
    }

    private static CompletableFuture<byte[]> fetch(Tile tile, Cached cached) {
        var builder = HttpRequest.newBuilder(URI.create("https://tile.openstreetmap.org/" + tile.path()))
                .header("User-Agent", "AnuarioDigitalHogwarts-DEIN/0.1 (desktop-javafx; classroom project)")
                .timeout(Duration.ofSeconds(5)).GET();
        if (cached != null) {
            // Envía los identificadores disponibles para que el servidor pueda validar la copia local.
            conditional(builder, cached, "etag", "If-None-Match");
            conditional(builder, cached, "last-modified", "If-Modified-Since");
        }
        return HttpLog.send(HTTP, builder.build(), HttpResponse.BodyHandlers.ofByteArray()).thenApplyAsync(response -> {
            if (response.statusCode() == 304 && cached != null) {
                cache(tile, response, cached.bytes(), cached.headers());
                return cached.bytes();
            }
            if (response.statusCode() != 200
                    || !response.headers().firstValue("Content-Type").orElse("").startsWith("image/png")) {
                throw new IllegalStateException("Tesela no disponible");
            }
            cache(tile, response, response.body(), new Properties());
            return response.body();
        });
    }

    private static void conditional(HttpRequest.Builder builder, Cached cached, String key, String header) {
        String value = cached.headers().getProperty(key);
        if (value != null && !value.isBlank()) builder.header(header, value);
    }

    private static void cache(Tile tile, HttpResponse<byte[]> response, byte[] bytes, Properties headers) {
        for (String key : new String[]{"etag", "last-modified", "cache-control", "expires"}) {
            response.headers().firstValue(key).ifPresent(value -> headers.setProperty(key, value));
        }
        String control = headers.getProperty("cache-control", "");
        if (control.contains("no-store")) {
            try {
                Files.deleteIfExists(file(tile));
                Files.deleteIfExists(metadata(file(tile)));
            } catch (IOException ignored) { }
            return;
        }
        var age = MAX_AGE.matcher(control);
        Instant expiry = Instant.now().plus(Duration.ofDays(7));
        try {
            if (age.find()) {
                long remaining = Long.parseLong(age.group(1))
                        - response.headers().firstValueAsLong("Age").orElse(0);
                expiry = Instant.now().plusSeconds(Math.max(0, remaining));
            } else if (headers.containsKey("expires")) {
                expiry = ZonedDateTime.parse(headers.getProperty("expires"),
                        DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            }
        } catch (DateTimeParseException | NumberFormatException ignored) {
            // Si las cabeceras no son válidas, se mantiene el plazo de siete días.
        }
        if (control.contains("no-cache")) expiry = Instant.now();
        Path file = file(tile);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "tile-", ".tmp");
            try {
                Files.write(temporary, bytes);
                Files.setLastModifiedTime(temporary, java.nio.file.attribute.FileTime.from(expiry));
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                try (var output = Files.newOutputStream(metadata(file))) { headers.store(output, null); }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException ignored) {
            // La tesela puede mostrarse aunque falle su escritura en caché.
        }
    }

    private MapTiles() {}
}
