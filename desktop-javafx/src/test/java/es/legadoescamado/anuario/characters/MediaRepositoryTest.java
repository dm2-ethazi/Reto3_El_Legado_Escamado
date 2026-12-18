package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.characters.MediaRepository.Kind;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class MediaRepositoryTest {
    private static final UUID HARRY = UUID.fromString("a1300000-0000-4000-8000-000000000001");

    @Test
    void limitsAreIndependentAndDemoRejectsOversizeBeforeProbing(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        assertEquals(26_214_400L, MediaRepository.maximumBytes(Kind.PROFILE));
        assertEquals(26_214_400L, MediaRepository.maximumBytes(Kind.IMAGE));
        assertEquals(52_428_800L, MediaRepository.maximumBytes(Kind.VIDEO));
        var file = dir.resolve("oversize.mp4");
        try (var sparse = new java.io.RandomAccessFile(file.toFile(), "rw")) {
            sparse.setLength(MediaRepository.VIDEO_LIMIT + 1);
        }
        var repository = new MockCharacterRepository(dir.resolve("members.json"));
        var error = assertThrows(CompletionException.class,
                () -> repository.importMedia(HARRY, Kind.VIDEO, List.of(file), 1000L).toCompletableFuture().join());
        assertTrue(error.getCause().getCause().getMessage().contains("50 MiB"));
    }

    @Test
    void validatesMp4DurationAtSixtySecondBoundary() throws Exception {
        var dir = Files.createTempDirectory("anuario-video-");
        var accepted = dir.resolve("limite.mp4");
        var rejected = dir.resolve("superior.mp4");
        var corrupt = dir.resolve("corrupto.mp4");
        try {
            Files.write(accepted, mp4(60_000));
            Files.write(rejected, mp4(60_001));
            Files.writeString(corrupt, "not an mp4");
            assertEquals(60_000, LocalMediaFiles.videoDuration(accepted));
            assertTrue(assertThrows(IOException.class, () -> LocalMediaFiles.videoDuration(rejected))
                    .getMessage().contains("60 segundos"));
            assertThrows(IOException.class, () -> LocalMediaFiles.videoDuration(corrupt));
        } finally {
            Files.deleteIfExists(accepted);
            Files.deleteIfExists(rejected);
            Files.deleteIfExists(corrupt);
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void managesFilesByUuidAndKeepsPortraitIndependent() throws Exception {
        var dir = Files.createTempDirectory("anuario-media-");
        var store = dir.resolve("members.json");
        var input = dir.resolve("imagen.png");
        var download = dir.resolve("copia.png");
        try {
            ImageIO.write(new BufferedImage(10, 15, BufferedImage.TYPE_INT_RGB), "PNG", input.toFile());
            var repository = new MockCharacterRepository(store);
            var member = repository.importMedia(HARRY, Kind.PROFILE, List.of(input), null).toCompletableFuture().join();
            repository.importMedia(HARRY, Kind.IMAGE, List.of(input, input), null).toCompletableFuture().join();
            var reopened = new MockCharacterRepository(store);
            var entries = reopened.findMedia(HARRY).toCompletableFuture().join();
            var managed = entries.stream().filter(item -> item.reference().startsWith("media:")).toList();
            assertEquals(3, managed.size());
            assertEquals(3, managed.stream().map(MediaRepository.Item::id).distinct().count());
            var gallery = managed.stream().filter(item -> item.kind() == Kind.IMAGE).findFirst().orElseThrow();
            reopened.download(gallery, download, false).toCompletableFuture().join();
            assertArrayEquals(Files.readAllBytes(input), Files.readAllBytes(download));
            assertThrows(CompletionException.class, () -> reopened.download(gallery, download, false).toCompletableFuture().join());
            assertEquals(member.fotografia(), reopened.deleteMedia(gallery).toCompletableFuture().join().fotografia());
            assertThrows(CompletionException.class, () -> reopened.deleteMedia(gallery).toCompletableFuture().join());
            var photo = managed.stream().filter(item -> item.kind() == Kind.PROFILE).findFirst().orElseThrow();
            assertNull(reopened.deleteMedia(photo).toCompletableFuture().join().fotografia());
            assertTrue(Files.isRegularFile(input));
            assertTrue(new MockCharacterRepository(store).findMedia(HARRY).toCompletableFuture().join().stream()
                    .noneMatch(item -> item.kind() == Kind.PROFILE));
        } finally {
            cleanup(store);
            Files.deleteIfExists(input);
            Files.deleteIfExists(download);
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void rejectsCorruptionAndRollsBackFilesWhenMetadataCannotBeWritten() throws Exception {
        var dir = Files.createTempDirectory("anuario-media-failure-");
        var store = dir.resolve("members.json");
        var input = dir.resolve("imagen.png");
        var video = dir.resolve("video.mp4");
        try {
            Files.writeString(input, "contenido falso");
            Files.writeString(video, "contenido falso");
            var repository = new MockCharacterRepository(store);
            assertThrows(CompletionException.class,
                    () -> repository.importMedia(HARRY, Kind.IMAGE, List.of(input), null).toCompletableFuture().join());
            assertThrows(CompletionException.class,
                    () -> repository.importMedia(HARRY, Kind.VIDEO, List.of(video), 2000L).toCompletableFuture().join());
            Files.createDirectory(store);
            ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "PNG", input.toFile());
            assertThrows(CompletionException.class,
                    () -> repository.importMedia(HARRY, Kind.IMAGE, List.of(input), null).toCompletableFuture().join());
            try (var files = Files.list(LocalMediaFiles.folder(store))) { assertEquals(0, files.count()); }
            assertTrue(repository.findMedia(HARRY).toCompletableFuture().join().stream()
                    .noneMatch(item -> item.reference().startsWith("media:")));
        } finally {
            cleanup(store);
            Files.deleteIfExists(input);
            Files.deleteIfExists(video);
            Files.deleteIfExists(dir);
        }
    }

    private static void cleanup(Path store) throws Exception {
        var folder = LocalMediaFiles.folder(store);
        if (Files.isDirectory(folder)) {
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) Files.deleteIfExists(file);
            }
            Files.delete(folder);
        }
        Files.deleteIfExists(store);
    }

    private static byte[] mp4(int durationMillis) throws IOException {
        var movieHeader = java.nio.ByteBuffer.allocate(20).putInt(0).putInt(0).putInt(0)
                .putInt(1_000).putInt(durationMillis).array();
        return concat(atom("ftyp", new byte[0]), atom("mdat", new byte[0]),
                atom("moov", concat(atom("mvhd", movieHeader), atom("trak", new byte[0]))));
    }

    private static byte[] atom(String type, byte[] payload) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) {
            output.writeInt(payload.length + 8);
            output.writeBytes(type);
            output.write(payload);
        }
        return bytes.toByteArray();
    }

    private static byte[] concat(byte[]... parts) throws IOException {
        var bytes = new ByteArrayOutputStream();
        for (byte[] part : parts) bytes.write(part);
        return bytes.toByteArray();
    }
}
