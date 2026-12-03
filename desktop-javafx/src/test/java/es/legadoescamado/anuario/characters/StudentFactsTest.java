package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudentFactsTest {
    private static final String LEGACY = """
            {"id":"a1300000-0000-4000-8000-000000000048","nombre":"Ariadna Zarzal",
             "casa":"SLYTHERIN","rol":"Estudiante","nacimiento":"31 August 1982 or earlier",
             "nacionalidad":"British or Irish"}
            """;

    @Test
    void legacyDataStaysLiteralAndUnconfirmed() throws Exception {
        var profile = new ObjectMapper().readValue(LEGACY, CharacterProfile.class);
        assertNull(profile.nacimientoConfirmado());
        assertTrue(profile.nacionalidadesConfirmadas().isEmpty());
        assertEquals("31 August 1982 or earlier (sin confirmar)", StudentFacts.birth(profile).reportText());
        assertEquals("British or Irish (sin confirmar)", StudentFacts.nationalities(profile).reportText());
    }

    @Test
    void confirmationsHaveIndependentPriorityAndCanBeCleared() throws Exception {
        var profile = new ObjectMapper().readValue(LEGACY, CharacterProfile.class);
        var date = LocalDate.of(1982, 8, 25);
        var birthOnly = profile.withStudentDetails(profile.nombre(), profile.casa(), date, List.of());
        assertEquals("25/08/1982", StudentFacts.birth(birthOnly).reportText());
        assertEquals(StudentFacts.Status.PROVISIONAL, StudentFacts.nationalities(birthOnly).status());
        var nationalityOnly = birthOnly.withStudentDetails(profile.nombre(), profile.casa(), null,
                List.of("GB", "IE", "GB"));
        assertEquals(List.of("GB", "IE"), nationalityOnly.nacionalidadesConfirmadas());
        assertEquals(List.of("Británica", "Irlandesa"), StudentFacts.nationalities(nationalityOnly).values());
        assertEquals(StudentFacts.Status.PROVISIONAL, StudentFacts.birth(nationalityOnly).status());
        assertEquals(profile.nacimiento(), nationalityOnly.nacimiento());
        assertEquals(profile.nacionalidad(), nationalityOnly.nacionalidad());
        var cleared = nationalityOnly.withStudentDetails(profile.nombre(), profile.casa(), null, List.of());
        assertEquals("British or Irish", StudentFacts.nationalities(cleared).values().getFirst());
    }

    @Test
    void reloadsConfirmedFieldsAndPreservesOtherRecords() throws Exception {
        var directory = Files.createTempDirectory("anuario-confirmaciones-");
        var store = directory.resolve("personajes.json");
        try {
            Files.writeString(store, "[" + LEGACY + "]");
            var profile = new ObjectMapper().readValue(LEGACY, CharacterProfile.class);
            var repository = new MockCharacterRepository(store);
            repository.save(profile.withStudentDetails(profile.nombre(), profile.casa(),
                    LocalDate.of(1982, 8, 25), List.of("GB", "IE"))).toCompletableFuture().join();
            var json = new ObjectMapper().readTree(store.toFile()).get(0);
            assertEquals("1982-08-25", json.get("nacimiento_confirmado").asText());
            assertTrue(json.get("nacionalidades_confirmadas").isArray());
            var restarted = new MockCharacterRepository(store);
            var saved = restarted.findById(profile.id()).toCompletableFuture().join().orElseThrow();
            assertEquals("25/08/1982", StudentFacts.birth(saved).reportText());
            assertEquals("British or Irish", saved.nacionalidad());
            assertEquals(50, restarted.search(new CharacterRepository.Query("", null, 0, 10, List.of()))
                    .toCompletableFuture().join().total());
        } finally {
            Files.deleteIfExists(store);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void searchesNationalitiesWithoutAccentsAndHandlesMissingData() throws Exception {
        var catalog = NationalityCatalog.search("");
        assertEquals(116, catalog.size());
        assertEquals(116, catalog.stream().map(NationalityCatalog.Entry::id).distinct().count());
        assertEquals(116, catalog.stream().map(NationalityCatalog.Entry::english).distinct().count());
        var spanish = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es"));
        assertEquals(catalog.stream().map(NationalityCatalog.Entry::label).sorted(spanish).toList(),
                catalog.stream().map(NationalityCatalog.Entry::label).toList());
        assertEquals("GB", NationalityCatalog.search("BRITANICA").getFirst().id());
        assertEquals("GB", NationalityCatalog.search("BRITISH").getFirst().id());
        assertEquals("ES", NationalityCatalog.search("ESPANOLA").getFirst().id());
        assertEquals("ES", NationalityCatalog.search("spanish").getFirst().id());
        assertEquals("GB-ENG", NationalityCatalog.search("English").getFirst().id());
        assertEquals("GB-SCT", NationalityCatalog.search("Scottish").getFirst().id());
        assertEquals("GB-WLS", NationalityCatalog.search("Welsh").getFirst().id());
        assertTrue(NationalityCatalog.search("Norirlandesa").isEmpty());
        assertEquals("Norirlandesa", NationalityCatalog.label("GB-NIR"));
        assertTrue(NationalityCatalog.search("No especificada").isEmpty());
        assertEquals("Española", NationalityCatalog.label("ES"));
        var missing = new ObjectMapper().readValue("""
                {"id":"a1300000-0000-4000-8000-000000000048","nombre":"Ariadna Zarzal"}
                """, CharacterProfile.class);
        assertEquals("No registrado", StudentFacts.birth(missing).reportText());
        assertEquals("No registrado", StudentFacts.nationalities(missing).reportText());
    }
}
