package es.legadoescamado.anuario.characters;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProfilePhotoCacheTest {
    private static final String URL = "https://static.wikia.nocookie.net/harrypotter/images/d/df/Photo.png";

    @TempDir Path directory;

    @Test void requestsOriginalFormatOnlyForBareFandomImage() {
        assertEquals(URL + "/revision/latest?format=original", ProfilePhotoCache.remoteSource(URL));
        assertEquals(URL + "?cb=123", ProfilePhotoCache.remoteSource(URL + "?cb=123"));
        assertEquals("https://example.org/photo.png", ProfilePhotoCache.remoteSource("https://example.org/photo.png"));
        assertNull(ProfilePhotoCache.remoteSource(null));
    }

    @Test void triesReto1VariantsBeforeOriginalUrl() {
        assertEquals(java.util.List.of(
                java.net.URI.create(URL + "?format=original"),
                java.net.URI.create(URL + "/revision/latest?format=original"),
                java.net.URI.create(URL)), ProfilePhotoCache.downloadSources(URL));
    }

    @Test void preservesQueryAndDoesNotDuplicateFormat() {
        assertEquals(java.net.URI.create(URL + "?cb=123&format=original"),
                ProfilePhotoCache.downloadSources(URL + "?cb=123&format=webp").getFirst());
        assertEquals(java.util.List.of(java.net.URI.create(URL + "/revision/latest?format=original")),
                ProfilePhotoCache.downloadSources(URL + "/revision/latest?format=original"));
        assertTrue(ProfilePhotoCache.downloadSources("https://example.org/photo.png").isEmpty());
    }

    @Test void resolvesOnlyExplicitCopyForExactReference() throws Exception {
        assertNull(ProfilePhotoCache.localCopy(URL, directory));
        Path copy = directory.resolve(ProfilePhotoCache.key(URL) + ".png");
        Files.write(copy, new byte[]{1, 2, 3});
        assertEquals(copy.toUri(), ProfilePhotoCache.localCopy(URL, directory));
        assertNull(ProfilePhotoCache.localCopy(URL + "?cb=2", directory));
        assertNull(ProfilePhotoCache.localCopy("https://example.org/photo.png", directory));
        Files.write(copy, new byte[0]);
        assertNull(ProfilePhotoCache.localCopy(URL, directory));
    }
    @Test void importsValidPhotoAndPreservesExactReference() throws Exception {
        var image = new java.awt.image.BufferedImage(20, 10, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Path source = directory.resolve("original.jpg");
        assertTrue(javax.imageio.ImageIO.write(image, "jpg", source.toFile()));
        var stored = ProfilePhotoCache.importPhoto(URL, source, directory);
        assertEquals(stored, ProfilePhotoCache.localCopy(URL, directory));
        assertNull(ProfilePhotoCache.localCopy(URL + "?cb=2", directory));
        var decoded = javax.imageio.ImageIO.read(Path.of(stored).toFile());
        assertEquals(20, decoded.getWidth());
        assertEquals(10, decoded.getHeight());
    }

    @Test void rejectsHtmlWithoutCreatingCopy() throws Exception {
        Path source = directory.resolve("blocked.png");
        Files.writeString(source, "<html>Just a moment...</html>");
        assertThrows(java.io.IOException.class, () -> ProfilePhotoCache.importPhoto(URL, source, directory));
        assertNull(ProfilePhotoCache.localCopy(URL, directory));
    }

    @Test void ignoresUnsupportedRemoteReferences() throws Exception {
        assertNull(ProfilePhotoCache.fetch("https://example.org/photo.png").get());
        assertNull(ProfilePhotoCache.fetch(null).get());
    }
}
