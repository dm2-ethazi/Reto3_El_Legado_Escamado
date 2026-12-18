package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.characters.CharacterProfile.Magia;
import es.legadoescamado.anuario.characters.MagicRepository.MagicException;
import org.junit.jupiter.api.Test;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import static es.legadoescamado.anuario.characters.MagicRepository.Failure.*;
import static org.junit.jupiter.api.Assertions.*;

class MagicRepositoryTest {
    private static final UUID HARRY = UUID.fromString("a1300000-0000-4000-8000-000000000001");
    private static final UUID RON = UUID.fromString("a1300000-0000-4000-8000-000000000003");

    @Test
    void supportsMagicForEveryAuthorizedRole() {
        var repository = new MockCharacterRepository();
        for (var role : MemberEligibility.Role.values()) {
            var matches = result(repository.search(new CharacterRepository.Query("", null, role, 0, 50, List.of())));
            var member = matches.items().stream().filter(profile -> profile.magia() == null).findFirst().orElseThrow();
            var empty = result(repository.createMagic(member.id()));
            var magic = result(repository.updateMagic(member.id(), empty, empty.withPatronus("Nutria")));
            assertEquals(magic, result(repository.findMagic(member.id())).orElseThrow());
            result(repository.deleteMagic(member.id(), magic));
            assertEquals(role.toString(), result(repository.findById(member.id())).orElseThrow().rol());
        }
    }

    @Test
    void managesDocumentAndComplementsWithRestartAndPreservesPersonalData() throws Exception {
        var directory = Files.createTempDirectory("magic-crud-");
        var store = directory.resolve("personajes.json");
        try {
            var repository = new MockCharacterRepository(store);
            assertTrue(result(repository.findMagic(RON)).isEmpty());
            var harry = result(repository.findById(HARRY)).orElseThrow();
            assertEquals(2, result(repository.findMagic(HARRY)).orElseThrow().varitas().size());

            var empty = result(repository.createMagic(RON));
            assertEquals(new Magia(null, List.of(), null), empty);
            var patronus = result(repository.updateMagic(RON, empty, empty.withPatronus("  Nutria  ")));
            assertEquals("Nutria", patronus.patronus());
            var wands = result(repository.updateMagic(RON, patronus, patronus.withPatronus("Liebre")
                    .withWand(0, "Acebo y pluma de fénix").withWand(1, "Vid y fibra de dragón")));
            var edited = result(repository.updateMagic(RON, wands, wands.withWand(1, "Espino y unicornio")));
            assertEquals(List.of("Acebo y pluma de fénix", "Espino y unicornio"), edited.varitas());
            var remaining = result(repository.updateMagic(RON, edited, edited.withoutWand(0)));
            assertEquals(List.of("Espino y unicornio"), remaining.varitas());
            String longStory = "«Crónica del anuario» & <notas>\n\n" + "Línea con tildes y ñ. ".repeat(600);
            var story = result(repository.updateMagic(RON, remaining, remaining.withHistory(longStory)));
            var revised = result(repository.updateMagic(RON, story, story.withHistory(longStory + "\nFin.")));
            var reopened = new MockCharacterRepository(store);
            assertEquals(revised, result(reopened.findMagic(RON)).orElseThrow());
            var removed = result(reopened.updateMagic(RON, revised, new Magia(null, revised.varitas(), null)));
            assertNull(removed.patronus());
            assertNull(removed.historia());
            assertEquals(revised.varitas(), removed.varitas());

            var deletedHarry = result(reopened.findMagic(HARRY)).orElseThrow();
            result(reopened.deleteMagic(HARRY, deletedHarry));
            var personal = harry.withStudentDetails(harry.nombre(), harry.casa(), LocalDate.of(1980, 7, 31),
                    List.of("GB", "IE"));
            assertEquals(personal.withMagic(null), result(reopened.save(personal)));
            var restarted = new MockCharacterRepository(store);
            assertTrue(result(restarted.findMagic(HARRY)).isEmpty());
            assertEquals(personal.withMagic(null), result(restarted.findById(HARRY)).orElseThrow());
            assertEquals(removed, result(restarted.findMagic(RON)).orElseThrow());
        } finally {
            Files.deleteIfExists(store);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void validatesValuesAndRejectsDuplicateOrStaleWrites() {
        var repository = new MockCharacterRepository();
        assertThrows(IllegalArgumentException.class, () -> result(repository.findMagic(null)));
        assertReason(STUDENT_MISSING, repository.createMagic(new UUID(0, 0)));
        var empty = result(repository.createMagic(RON));
        assertReason(CONFLICT, repository.createMagic(RON));
        assertThrows(IllegalArgumentException.class, () -> empty.withPatronus(" \n"));
        assertThrows(IllegalArgumentException.class, () -> empty.withHistory(null));
        assertThrows(IllegalArgumentException.class, () -> empty.withWand(0, " "));
        var wand = result(repository.updateMagic(RON, empty, empty.withWand(0, "Vid y fénix")));
        assertThrows(IllegalArgumentException.class, () -> wand.withWand(1, " VID   Y FENIX "));
        assertThrows(IllegalArgumentException.class, () -> result(repository.updateMagic(RON, wand,
                new Magia(null, List.of("Vid y fénix", "VID Y FENIX"), null))));
        assertReason(CONFLICT, repository.updateMagic(RON, empty, empty.withPatronus("Nutria")));
        assertReason(CONFLICT, repository.deleteMagic(RON, empty));
        assertEquals(wand, result(repository.findMagic(RON)).orElseThrow());
        assertEquals(empty, new Magia(" ", Arrays.asList(null, " "), null));
    }

    @Test
    void failedWriteDoesNotChangeTheInMemoryDocument() throws Exception {
        var directory = Files.createTempDirectory("magic-write-");
        var blocker = Files.createFile(directory.resolve("sin-directorio"));
        try {
            var repository = new MockCharacterRepository(blocker.resolve("personajes.json"));
            assertThrows(UncheckedIOException.class, () -> result(repository.createMagic(RON)));
            assertTrue(result(repository.findMagic(RON)).isEmpty());
        } finally {
            Files.deleteIfExists(blocker);
            Files.deleteIfExists(directory);
        }
    }

    private static void assertReason(MagicRepository.Failure reason, CompletionStage<?> operation) {
        assertEquals(reason, assertThrows(MagicException.class, () -> result(operation)).reason());
    }

    private static <T> T result(CompletionStage<T> operation) {
        try {
            return operation.toCompletableFuture().join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            throw failure;
        }
    }
}
