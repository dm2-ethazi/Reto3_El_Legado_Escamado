package es.legadoescamado.anuario.reports;

import es.legadoescamado.anuario.AppLog;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.HttpCharacterRepository;
import es.legadoescamado.anuario.characters.LocalMediaFiles;
import es.legadoescamado.anuario.characters.ProfilePhotoCache;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.logging.Level;

/** Prepara el retrato para el informe y distingue la ausencia de foto de un error al cargarla. */
public record ReportPhoto(BufferedImage image, boolean failed) {
    private static final int MAX_BYTES = 25 * 1024 * 1024;
    private static final int TIMEOUT = 5_000;
    private static final int MAX_PIXELS = 40_000_000;
    private static final int MAX_SOURCE_EDGE = 12_000;
    private static final int MAX_EDGE = 900;

    public static ReportPhoto load(CharacterProfile profile, boolean demo) throws InterruptedException {
        try {
            URI uri;
            if (demo) {
                if (profile.fotografia() == null || profile.fotografia().isBlank()) return new ReportPhoto(null, false);
                uri = LocalMediaFiles.resolve(LocalMediaFiles.defaultMemberStore(), profile.fotografia());
                if (uri == null) throw new IOException("Referencia local de perfil no disponible.");
            } else {
                // Reutiliza la imagen de Fandom y la caché persistente del visor de fichas.
                if (profile.remoteVersion() != null && ProfilePhotoCache.supports(profile.fotografia())) {
                    try { uri = ProfilePhotoCache.fetch(profile.fotografia()).get(); }
                    catch (java.util.concurrent.ExecutionException error) { throw new IOException("No se pudo recuperar la foto.", error); }
                    if (uri == null) throw new IOException("Fotografía remota no disponible.");
                } else {
                    uri = HttpCharacterRepository.reportPhoto(profile);
                }
                if (uri == null) return new ReportPhoto(null, false);
            }
            return new ReportPhoto(decode(read(uri)), false);
        } catch (IOException | RuntimeException failure) {
            ReportPreparation.checkCancelled();
            AppLog.event(Level.WARNING, "ReportPhoto", "Foto de informe no disponible", failure);
            return new ReportPhoto(null, true);
        }
    }

    private static byte[] read(URI uri) throws IOException, InterruptedException {
        var connection = uri.toURL().openConnection();
        connection.setUseCaches(false);
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        var http = connection instanceof HttpURLConnection remote ? remote : null;
        if (http != null) http.setInstanceFollowRedirects(false);
        long start = System.nanoTime();
        int status = 0;
        long deadline = start + 10_000_000_000L;
        try {
            if (http != null && (status = http.getResponseCode()) != 200) throw new IOException("Respuesta HTTP de foto no válida.");
            if (connection.getContentLengthLong() > MAX_BYTES) throw new IOException("La foto supera el límite en bytes.");
            try (var input = connection.getInputStream(); var output = new ByteArrayOutputStream()) {
                var chunk = new byte[8192];
                for (int count; (count = input.read(chunk)) != -1;) {
                    ReportPreparation.checkCancelled();
                    if (System.nanoTime() > deadline || output.size() + count > MAX_BYTES) {
                        throw new IOException("La foto supera el límite de tiempo o tamaño.");
                    }
                    output.write(chunk, 0, count);
                }
                return output.toByteArray();
            }
        } finally {
            if (http != null) {
                es.legadoescamado.anuario.api.HttpLog.response("GET foto de informe", start, status,
                        status == 0 ? null : http.getHeaderField("X-Request-ID"), null);
                http.disconnect();
            }
        }
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("La foto no es una imagen compatible.");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || Math.max(width, height) > MAX_SOURCE_EDGE
                        || (long) width * height > MAX_PIXELS) {
                    throw new IOException("Dimensiones de foto no admitidas.");
                }
                int step = Math.max(1, (Math.max(width, height) + MAX_EDGE - 1) / MAX_EDGE);
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, parameters);
            } finally {
                reader.dispose();
            }
        }
    }
}
