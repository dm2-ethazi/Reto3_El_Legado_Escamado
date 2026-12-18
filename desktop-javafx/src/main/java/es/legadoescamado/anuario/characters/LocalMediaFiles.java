package es.legadoescamado.anuario.characters;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

/** Gestiona los archivos multimedia locales y comprueba la estructura de las imágenes y los vídeos MP4. */
public final class LocalMediaFiles {
    private LocalMediaFiles() {}

    public static Path defaultMemberStore() {
        return Path.of(System.getProperty("anuario.students.store", "datos-locales/personajes.json"));
    }

    static Path folder(Path store) {
        return store.toAbsolutePath().resolveSibling(store.getFileName() + "-media");
    }

    public static URI resolve(Path store, String reference) {
        if (reference == null) return null;
        if (reference.startsWith("/images/") || reference.startsWith("/demo/media/")) {
            var resource = LocalMediaFiles.class.getResource(reference);
            return resource == null ? null : URI.create(resource.toExternalForm());
        }
        if (reference.matches("media:[0-9a-f-]{36}\\.(?:jpg|png|mp4)")) {
            return folder(store).resolve(reference.substring(6)).toUri();
        }
        return null;
    }

    static String imageMime(Path file) throws IOException {
        try (var stream = ImageIO.createImageInputStream(file.toFile())) {
            if (stream == null) throw new IOException("No se pudo leer la imagen.");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("El archivo no contiene una imagen válida.");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) throw new IOException("Selecciona una imagen JPG o PNG.");
                var sample = reader.getDefaultReadParam();
                int step = Math.max(1, Math.max(reader.getWidth(0), reader.getHeight(0)) / 512);
                sample.setSourceSubsampling(step, step, 0, 0);
                reader.read(0, sample);
                return "image/" + format;
            } finally { reader.dispose(); }
        }
    }

    static String copy(Path store, Path source, UUID id, String mime) throws IOException {
        var directory = Files.createDirectories(folder(store));
        String extension = switch (mime) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            default -> ".mp4";
        };
        Path destination = directory.resolve(id + extension);
        Path temporary = Files.createTempFile(directory, "import-", ".tmp");
        try {
            Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temporary, destination);
            return "media:" + destination.getFileName();
        } finally { Files.deleteIfExists(temporary); }
    }

    public static long videoDuration(Path file) throws IOException {
        try (var input = new java.io.RandomAccessFile(file.toFile(), "r")) {
            long end = input.length();
            if (atom(input, 0, end, "ftyp") == null || atom(input, 0, end, "mdat") == null) {
                throw new IOException("Selecciona un archivo MP4 válido.");
            }
            var movie = atom(input, 0, end, "moov");
            if (movie == null || atom(input, movie[0], movie[1], "trak") == null) {
                throw new IOException("No se encontró una pista de vídeo válida.");
            }
            var header = atom(input, movie[0], movie[1], "mvhd");
            if (header != null) {
                input.seek(header[0]);
                int version = input.readUnsignedByte();
                if (version <= 1 && header[1] - header[0] >= (version == 0 ? 20 : 32)) {
                    input.seek(header[0] + (version == 0 ? 12 : 20));
                    long scale = Integer.toUnsignedLong(input.readInt());
                    long units = version == 0 ? Integer.toUnsignedLong(input.readInt()) : input.readLong();
                    if (scale > 0 && units > 0) {
                        if (units > 60L * scale) throw new IOException("El vídeo supera los 60 segundos.");
                        return Math.round(1000d * units / scale);
                    }
                }
            }
            throw new IOException("No se pudo determinar la duración del vídeo.");
        }
    }

    private static long[] atom(java.io.RandomAccessFile input, long start, long end, String type) throws IOException {
        int target = java.nio.ByteBuffer.wrap(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII)).getInt();
        for (long offset = start; offset <= end - 8;) {
            input.seek(offset);
            long size = Integer.toUnsignedLong(input.readInt());
            int kind = input.readInt();
            int header = size == 1 ? 16 : 8;
            if (size == 1) {
                if (end - offset < 16) break;
                size = input.readLong();
            } else if (size == 0) size = end - offset;
            if (size < header || size > end - offset) break;
            if (kind == target) return new long[]{offset + header, offset + size};
            offset += size;
        }
        return null;
    }

    static void remove(Path store, String reference) {
        if (reference == null || !reference.startsWith("media:")) return;
        URI uri = resolve(store, reference);
        if (uri == null) return;
        Path path = Path.of(uri);
        try { Files.deleteIfExists(path); }
        catch (IOException ignored) { path.toFile().deleteOnExit(); }
    }
}
