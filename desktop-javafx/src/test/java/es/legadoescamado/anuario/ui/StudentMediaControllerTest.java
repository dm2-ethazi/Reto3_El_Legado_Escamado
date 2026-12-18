package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.ProfilePhotoCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

@ResourceLock("java.lang.System.properties")
class StudentMediaControllerTest {
    @TempDir Path home;

    @Test void viewerReusesCachedFullPhoto() throws Exception {
        String previous = System.getProperty("user.home");
        try {
            System.setProperty("user.home", home.toString());
            String reference = "https://static.wikia.nocookie.net/harrypotter/images/d/df/ViewerTest.png";
            Path original = home.resolve("original.png");
            assertTrue(ImageIO.write(new BufferedImage(300, 180, BufferedImage.TYPE_INT_RGB), "png", original.toFile()));
            URI cached = ProfilePhotoCache.importPhoto(reference, original).get(5, TimeUnit.SECONDS);
            URI resolved = StudentMediaController.profileImageSource(reference).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(cached, resolved);
            assertEquals("file", resolved.getScheme());
            var picture = ImageIO.read(Path.of(resolved).toFile());
            assertEquals(300, picture.getWidth());
            assertEquals(180, picture.getHeight());
        } finally {
            if (previous == null) System.clearProperty("user.home");
            else System.setProperty("user.home", previous);
        }
    }

    @Test void keepsOrdinaryImageUrl() throws Exception {
        String reference = "https://example.org/photo.png";
        assertEquals(URI.create(reference), StudentMediaController.profileImageSource(reference)
                .toCompletableFuture().get(5, TimeUnit.SECONDS));
    }

    @Test void missingImageReturnsNoSource() throws Exception {
        assertNull(StudentMediaController.profileImageSource(null).toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertNull(StudentMediaController.profileImageSource(" ").toCompletableFuture().get(5, TimeUnit.SECONDS));
    }
}
