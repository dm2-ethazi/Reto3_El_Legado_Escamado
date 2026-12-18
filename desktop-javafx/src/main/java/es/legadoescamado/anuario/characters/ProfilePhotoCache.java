package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.AppLog;

import es.legadoescamado.anuario.api.HttpLog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.*;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Descarga estándar de retratos y copias locales asociadas a la URL exacta. */
public final class ProfilePhotoCache {
    private static final long MAX_BYTES = 12L * 1024 * 1024;

    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3, task -> {
        Thread thread = new Thread(task, "fotos-api");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2).connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Map<String, CompletableFuture<URI>> PENDING = new java.util.HashMap<>();
    private static final Map<String, Long> FAILURES = new LinkedHashMap<>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> entry) {
            return size() > 1024;
        }
    };

    private ProfilePhotoCache() {}

    public static boolean supports(String reference) { return fandom(reference) != null; }

    /** Recupera una foto sin bloquear el hilo de JavaFX ni insistir ante un rechazo. */
    public static synchronized CompletableFuture<URI> fetch(String reference) {
        URI cached = localCopy(reference);
        if (cached != null || !supports(reference)) return CompletableFuture.completedFuture(cached);
        Long failedAt = FAILURES.get(reference);
        if (failedAt != null && System.nanoTime() - failedAt < TimeUnit.MINUTES.toNanos(5)) {
            return CompletableFuture.completedFuture(null);
        }
        var pending = PENDING.get(reference);
        if (pending != null) return pending;
        var future = CompletableFuture.supplyAsync(() -> {
            try {
                return store(reference, downloadPhoto(reference), directory(), false);
            } catch (IOException | RuntimeException error) {
                AppLog.event(java.util.logging.Level.WARNING, "ProfilePhotoCache", "Foto no disponible", error);
                return null;
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return null;
            }
        }, WORKERS);
        PENDING.put(reference, future);
        future.whenComplete((uri, error) -> {
            synchronized (ProfilePhotoCache.class) {
                PENDING.remove(reference);
                if (uri == null) FAILURES.put(reference, System.nanoTime());
                else FAILURES.remove(reference);
            }
        });
        return future;
    }

    /** Reutiliza el orden de variantes de RETO1, conservando la URL de la API como clave. */
    static List<URI> downloadSources(String reference) {
        URI original = fandom(reference);
        if (original == null) return List.of();
        var sources = new java.util.LinkedHashSet<URI>();
        // Se elimina el fragmento: no forma parte de una petición HTTP.
        String base = reference.split("#", 2)[0];
        URI clean = URI.create(base);
        String query = clean.getRawQuery();
        if (query == null || !java.util.Arrays.asList(query.split("&")).contains("format=original")) {
            // No duplicar el parámetro format si el proveedor ya especifica otro.
            var params = new java.util.ArrayList<String>();
            if (query != null) {
                for (String part : query.split("&")) {
                    if (!part.isEmpty() && !part.startsWith("format=")) params.add(part);
                }
            }
            params.add("format=original");
            sources.add(URI.create(base.split("\\?", 2)[0] + "?" + String.join("&", params)));
        }
        String path = clean.getRawPath();
        if (path != null && !path.contains("/revision/")
                && path.matches("/[^/]+/images/[^/]+/[^/]+/[^/]+\\.(?i:png|jpe?g|gif|webp)")) {
            // Variante original que existía en el cargador, pero no se utilizaba.
            String bare = base.split("\\?", 2)[0];
            String revision = remoteSource(bare);
            if (revision.equals(bare)) revision = bare + "/revision/latest?format=original";
            sources.add(URI.create(revision));
        }
        sources.add(clean);
        return List.copyOf(sources);
    }

    private static BufferedImage downloadPhoto(String reference) throws IOException, InterruptedException {
        IOException last = new IOException("Sin URL de fotografía válida");
        for (URI source : downloadSources(reference)) {
            try {
                BufferedImage image = decode(download(source));
                AppLog.event(java.util.logging.Level.FINE, "ProfilePhotoCache", "Foto descargada", null);
                return image;
            } catch (IOException failure) {
                last = failure;
                AppLog.event(java.util.logging.Level.WARNING, "ProfilePhotoCache", "Fallo de descarga de foto", failure);
                if (failure instanceof RateLimited) break;
            }
        }
        throw last;
    }

    private static final class RateLimited extends IOException {
        RateLimited() { super("HTTP 429: límite de solicitudes del proveedor"); }
    }

    private static byte[] download(URI uri) throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            if (!supports(uri.toString())) throw new IOException("Redirección fuera del proveedor");
            var builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "Mozilla/5.0 (compatible; ETHAZI-JavaFX/1.0)")
                    .header("Accept", "image/jpeg,image/png,image/gif,image/*;q=0.5");
            if (uri.getRawPath().startsWith("/harrypotter/")) {
                builder.header("Referer", "https://harrypotter.fandom.com/");
            }
            var request = builder.GET().build();
            var future = HttpLog.send(HTTP, request, info -> info.statusCode() == 200
                    ? new LimitedBody() : HttpResponse.BodySubscribers.replacing(new byte[0]));
            HttpResponse<byte[]> response;
            try { response = future.get(15, TimeUnit.SECONDS); }
            catch (ExecutionException | TimeoutException error) {
                future.cancel(true);
                throw new IOException("Descarga no disponible", error);
            } catch (InterruptedException stopped) {
                future.cancel(true);
                throw stopped;
            }
            int status = response.statusCode();
            if (status == 200) {
                if (!response.headers().firstValue("Content-Type").orElse("")
                        .toLowerCase(java.util.Locale.ROOT).startsWith("image/")) {
                    throw new IOException("La respuesta no es una imagen");
                }
                return response.body();
            }
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                uri = uri.resolve(response.headers().firstValue("Location")
                        .orElseThrow(() -> new IOException("Redirección sin destino")));
                continue;
            }
            if (status == 429) throw new RateLimited();
            throw new IOException("HTTP " + status + " (" + response.headers().firstValue("Content-Type").orElse("sin tipo") + ")");
        }
        throw new IOException("Demasiadas redirecciones");
    }

    /** Limita la respuesta incluso cuando no hay Content-Length. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        public void onNext(List<ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if ((long) bytes.size() + buffer.remaining() > MAX_BYTES) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("Imagen demasiado grande"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(bytes.toByteArray()); }
    }

    public static CompletableFuture<URI> importPhoto(String reference, Path file) {
        return CompletableFuture.supplyAsync(() -> {
            try { return importPhoto(reference, file, directory()); }
            catch (IOException error) { throw new CompletionException(error); }
        }, WORKERS);
    }

    static URI importPhoto(String reference, Path file, Path directory) throws IOException {
        if (!supports(reference)) throw new IOException("URL de fotografía no admitida");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] data = input.readNBytes((int) MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("Imagen demasiado grande (máximo 12 MB)");
            return store(reference, decode(data), directory, true);
        }
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (stream == null) throw new IOException("Imagen no válida");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Formato no compatible. Usa PNG o JPG.");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > 40_000_000L) {
                    throw new IOException("Dimensiones de imagen no admitidas");
                }
                var param = reader.getDefaultReadParam();
                int step = Math.max(1, (int) Math.ceil(Math.max(width, height) / 1200.0));
                param.setSourceSubsampling(step, step, 0, 0);
                var image = reader.read(0, param);
                if (image == null) throw new IOException("Imagen no válida");
                return image;
            } finally { reader.dispose(); }
        }
    }

    private static synchronized URI store(String reference, BufferedImage image, Path directory,
                                          boolean replace) throws IOException {
        URI existing = localCopy(reference, directory);
        if (!replace && existing != null) return existing;
        Files.createDirectories(directory);
        Path target = directory.resolve(key(reference) + ".png");
        Path temporary = Files.createTempFile(directory, "foto-", ".tmp");
        try {
            if (!ImageIO.write(image, "png", temporary.toFile()) || Files.size(temporary) > MAX_BYTES) {
                throw new IOException("No se pudo guardar la imagen PNG");
            }
            try { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target.toUri();
        } finally { Files.deleteIfExists(temporary); }
    }

    public static Path directory() {
        return Path.of(System.getProperty("user.home"), ".anuario", "fotos-api");
    }

    public static String key(String reference) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(reference.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static URI fandom(String reference) {
        if (reference == null || reference.isBlank()) return null;
        try {
            URI uri = URI.create(reference);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || !(uri.getPort() == -1 || uri.getPort() == 443)
                    || !("static.wikia.nocookie.net".equalsIgnoreCase(uri.getHost())
                    || "static.fandom.nocookie.net".equalsIgnoreCase(uri.getHost()))) return null;
            return uri;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static URI localCopy(String reference) {
        return localCopy(reference, directory());
    }

    static URI localCopy(String reference, Path directory) {
        if (fandom(reference) == null) return null;
        Path file = directory.resolve(key(reference) + ".png");
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0 && Files.size(file) <= MAX_BYTES
                    ? file.toUri() : null;
        } catch (java.io.IOException | SecurityException unavailable) {
            return null;
        }
    }

    /** Solicita el formato original mediante la URL pública de revisión del proveedor. */
    public static String remoteSource(String reference) {
        URI uri = fandom(reference);
        if (uri == null) return reference;
        String path = uri.getRawPath();
        if (uri.getRawQuery() != null || uri.getRawFragment() != null
                || path == null || !path.matches("/[^/]+/images/[^/]+/[^/]+/[^/]+\\.(?i:png|jpe?g|gif)")) {
            return reference;
        }
        return reference + "/revision/latest?format=original";
    }
}
