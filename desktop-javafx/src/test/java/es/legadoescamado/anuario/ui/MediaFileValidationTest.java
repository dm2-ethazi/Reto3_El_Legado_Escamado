package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.MediaRepository;
import es.legadoescamado.anuario.characters.MediaRepository.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MediaFileValidationTest {
    @TempDir Path temp;

    private Path file(String name, long length) throws Exception {
        Path path = temp.resolve(name);
        try (var data = new RandomAccessFile(path.toFile(), "rw")) { data.setLength(length); }
        return path;
    }

    @Test void exactImageAndVideoLimitsAreAcceptedBeforeUpload() throws Exception {
        Path image = file("perfil.png", 25L * 1024 * 1024);
        Path video = file("video.mp4", 50L * 1024 * 1024);
        assertTrue(MediaFileValidation.check(Kind.PROFILE, List.of(image)).isEmpty());
        assertTrue(MediaFileValidation.check(Kind.IMAGE, List.of(image)).isEmpty());
        assertTrue(MediaFileValidation.check(Kind.VIDEO, List.of(video)).isEmpty());
    }

    @Test void oneExtraByteProducesAnExplicitWarningForEveryUploadKind() throws Exception {
        for (Kind kind : Kind.values()) {
            Path oversized = file(kind.name(), MediaRepository.maximumBytes(kind) + 1);
            var issue = MediaFileValidation.check(kind, List.of(oversized)).orElseThrow();
            assertEquals("Archivo demasiado grande", issue.title());
            assertTrue(issue.message().contains(MediaRepository.sizeHint(kind)));
            assertTrue(issue.message().contains("bytes"));
            assertTrue(issue.message().contains(oversized.getFileName().toString()));
            assertTrue(issue.message().contains("No se ha enviado ningún archivo"));
        }
    }

    @Test void invalidImageInMultiSelectionRejectsEntireSelectionBeforeImport() throws Exception {
        Path small = file("correcta.jpg", 1024);
        Path large = file("demasiado-grande.png", MediaRepository.IMAGE_LIMIT + 1);
        var issue = MediaFileValidation.check(Kind.IMAGE, List.of(small, large)).orElseThrow();
        assertTrue(issue.message().contains("demasiado-grande.png"));
    }

    @Test void emptyMissingAndDirectoryAreRejected() throws Exception {
        assertEquals("Archivo vacío", MediaFileValidation.check(Kind.VIDEO, List.of(file("empty.mp4", 0))).orElseThrow().title());
        assertTrue(MediaFileValidation.check(Kind.PROFILE, List.of(temp.resolve("missing.jpg"))).isPresent());
        assertTrue(MediaFileValidation.check(Kind.IMAGE, List.of(temp)).isPresent());
    }
}
