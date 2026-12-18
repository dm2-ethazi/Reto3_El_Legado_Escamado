package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.CharacterRepository.Field;
import es.legadoescamado.anuario.characters.CharacterRepository.Query;
import es.legadoescamado.anuario.characters.CharacterRepository.Sort;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class MockCharacterRepositoryTest {
    private final MockCharacterRepository repository = new MockCharacterRepository();

    @Test
    void filtersLocalSpeciesBeforePaginatingAndDistinguishesCustomAndMissingValues() {
        var catalog = repository.search(new Query("HARRY POTTER", House.GRYFFINDOR, Role.STUDENT,
                0, 1, List.of(), "Human", CharacterRepository.SpeciesMatch.CATALOG)).toCompletableFuture().join();
        assertEquals(1, catalog.total());
        assertEquals("Humano", catalog.items().getFirst().especie());

        assertEquals(0, repository.search(new Query("HARRY POTTER", House.GRYFFINDOR, Role.STUDENT,
                0, 1, List.of(), "Human")).toCompletableFuture().join().total());
        assertEquals(1, repository.search(new Query("HARRY POTTER", House.GRYFFINDOR, Role.STUDENT,
                0, 1, List.of(), "humano")).toCompletableFuture().join().total());

        var missing = repository.search(new Query("", House.RAVENCLAW, Role.STUDENT, 0, 1, List.of(), null,
                CharacterRepository.SpeciesMatch.UNSPECIFIED)).toCompletableFuture().join();
        assertTrue(missing.total() > 0);
        assertNull(missing.items().getFirst().especie());
        assertEquals(missing.total(), repository.search(new Query("", House.RAVENCLAW, Role.STUDENT,
                missing.total(), 1, List.of(), null, CharacterRepository.SpeciesMatch.UNSPECIFIED))
                .toCompletableFuture().join().total());
    }

    @Test
    void rejectsStaleConfirmedMemberChangesAndDeletion() {
        var id = UUID.fromString("a1300000-0000-4000-8000-000000000101");
        var original = repository.findById(id).toCompletableFuture().join().orElseThrow();
        var first = original.withMemberDetails(original.nombre(), House.RAVENCLAW, original.rol(), null, List.of());
        var second = original.withMemberDetails("Borrador", original.casa(), original.rol(), null, List.of());
        repository.update(original, first).toCompletableFuture().join();
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> repository.update(original, second).toCompletableFuture().join());
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> repository.delete(original).toCompletableFuture().join());
        assertEquals(first, repository.findById(id).toCompletableFuture().join().orElseThrow());
        repository.delete(first).toCompletableFuture().join();
        assertTrue(repository.findById(id).toCompletableFuture().join().isEmpty());
    }

    @Test
    void filtersByRoleHouseAndTextAndMaintainsMagicAcrossRoleEditsAndLogicalDeletion() throws Exception {
        var directory = Files.createTempDirectory("comunidad-");
        var path = directory.resolve("personajes.json");
        try {
            var local = new MockCharacterRepository(path);
            var filtered = local.search(new Query("minerva", House.GRYFFINDOR, Role.DEPUTY, 0, 10, List.of()))
                    .toCompletableFuture().join();
            assertEquals(1, filtered.total());
            assertEquals(0, local.search(new Query("minerva", House.SLYTHERIN, Role.DEPUTY, 0, 10, List.of()))
                    .toCompletableFuture().join().total());

            var example = filtered.items().getFirst();
            var id = UUID.randomUUID();
            var member = new CharacterProfile(id, "Docente temporal", House.RAVENCLAW, "Profesor",
                    null, "dato original", "British or Irish", null, null, null, null, null, null,
                    List.of(), null, List.of("GB", "IE"));
            local.save(member).toCompletableFuture().join();
            var magic = local.createMagic(id).toCompletableFuture().join();
            var editedMagic = local.updateMagic(id, magic, magic.withPatronus("Nutria")).toCompletableFuture().join();
            var promoted = member.withMemberDetails(member.nombre(), member.casa(), "Director", null,
                    member.nacionalidadesConfirmadas());
            assertEquals(promoted.withMagic(editedMagic), local.save(promoted).toCompletableFuture().join());
            assertThrows(java.util.concurrent.CompletionException.class, () -> local.save(
                    promoted.withMemberDetails(member.nombre(), House.NONE, "Profesor", null, List.of()))
                    .toCompletableFuture().join());
            assertThrows(java.util.concurrent.CompletionException.class, () -> local.save(
                    promoted.withMemberDetails(member.nombre(), House.RAVENCLAW, "Exalumno", null, List.of()))
                    .toCompletableFuture().join());
            local.delete(id).toCompletableFuture().join();
            local.delete(example.id()).toCompletableFuture().join();
            var reopened = new MockCharacterRepository(path);
            assertTrue(reopened.findById(id).toCompletableFuture().join().isEmpty());
            assertTrue(reopened.findById(example.id()).toCompletableFuture().join().isEmpty());
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> reopened.save(promoted).toCompletableFuture().join());
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void loadsFiftyStableUniqueRecordsIncludingTheFortyOriginalStudents() throws Exception {
        var profiles = query("", null, 0, 50).items();
        assertEquals(50, profiles.size());
        assertEquals(50, profiles.stream().map(CharacterProfile::id).distinct().count());
        assertEquals(40, profiles.stream().filter(profile -> "Estudiante".equals(profile.rol())).count());
        var freshRepository = new MockCharacterRepository();
        var reloaded = freshRepository.search(new Query("", null, 0, 50, List.of()))
                .toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(profiles, reloaded.items());
        assertTrue(profiles.stream().anyMatch(profile -> profile.fotografia() == null));
        assertTrue(profiles.stream().anyMatch(profile -> profile.especie() == null));
        assertTrue(profiles.stream().allMatch(MemberEligibility::isEligibleProfile));
        assertEquals("a1300000-0000-4000-8000-000000000001",
                query("Harry Potter", null, 0, 10).items().getFirst().id().toString());
        assertFalse(MemberEligibility.isEligible("", House.GRYFFINDOR, MemberEligibility.Role.STUDENT));
        assertFalse(MemberEligibility.isEligible("Alumno", House.NONE, MemberEligibility.Role.STUDENT));
        assertFalse(MemberEligibility.isEligible("Alumno", House.GRYFFINDOR, null));
    }

    @Test
    void loadsIndividualProfilesByUuidAndKeepsMissingFields() throws Exception {
        var harry = repository.findById(UUID.fromString("a1300000-0000-4000-8000-000000000001"))
                .toCompletableFuture().get(5, TimeUnit.SECONDS).orElseThrow();
        assertEquals("Harry Potter", harry.nombre());
        assertEquals(2, harry.magia().varitas().size());
        assertEquals("Jardines de la Estación (lugar ficticio)", harry.ubicacionMuggle().nombre());
        var hermione = repository.findById(UUID.fromString("a1300000-0000-4000-8000-000000000002"))
                .toCompletableFuture().get(5, TimeUnit.SECONDS).orElseThrow();
        assertNull(hermione.nacimiento());
        assertNull(hermione.magia().patronus());
        assertEquals(1, hermione.magia().varitas().size());
        assertNull(hermione.fotografia());
        assertNull(hermione.multimedia());
        assertNull(hermione.ubicacionMuggle());
        assertTrue(repository.findById(new UUID(0, 0)).toCompletableFuture().get(5, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void searchesFullAndPartialNamesIgnoringCaseWithoutUsingAliases() throws Exception {
        assertEquals("Harry Potter", query(" HARRY POTTER ", null, 0, 10).items().getFirst().nombre());
        assertEquals("Hermione Granger", query("grang", null, 0, 10).items().getFirst().nombre());
        assertEquals(0, query("NINO QUE VIVIO", null, 0, 10).total());
        assertEquals(0, query("principe mestizo", null, 0, 10).total());
        assertEquals(0, query("inexistente", null, 0, 10).total());
    }

    @Test
    void filtersEachHouseAndCombinesWithNameSearch() throws Exception {
        int count = 0;
        for (House house : MemberEligibility.houses()) {
            var result = query("", house, 0, 40);
            assertTrue(result.total() >= 10);
            assertTrue(result.items().stream().allMatch(profile -> profile.house() == house));
            count += result.total();
        }
        assertEquals(50, count);
        assertEquals(0, query("", House.NONE, 0, 40).total());
        assertEquals(1, query("harry potter", House.GRYFFINDOR, 0, 10).total());
        assertEquals(0, query("harry potter", House.SLYTHERIN, 0, 10).total());
        assertEquals(0, query("nino que vivio", House.GRYFFINDOR, 0, 10).total());
    }

    @Test
    void sortsBeforePagingAndKeepsTotalsAtThePageBoundary() throws Exception {
        var order = List.of(new Sort(Field.NAME, false));
        var all = new HashSet<>();
        for (int i = 0; i < 5; i++) {
            var result = query("", null, i, 11, order);
            assertEquals(50, result.total());
            assertEquals(i == 4 ? 6 : 11, result.items().size());
            result.items().forEach(profile -> assertTrue(all.add(profile.id())));
            if (i == 0) {
                assertEquals("Zacharias Smith", result.items().getFirst().nombre());
            }
        }
        assertEquals(50, all.size());
        assertTrue(query("", null, 5, 11, order).items().isEmpty());
    }

    private CharacterRepository.Page query(String text, House house, int page, int size, Sort... sort) throws Exception {
        return query(text, house, page, size, List.of(sort));
    }

    private CharacterRepository.Page query(String text, House house, int page, int size, List<Sort> sort) throws Exception {
        return repository.search(new Query(text, house, page, size, sort)).toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
}
