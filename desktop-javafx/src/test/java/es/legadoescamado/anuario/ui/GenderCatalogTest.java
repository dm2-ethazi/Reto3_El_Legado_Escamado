package es.legadoescamado.anuario.ui;

import org.junit.jupiter.api.Test;
import java.util.List;
import es.legadoescamado.anuario.config.Texts;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.NationalityCatalog;
import static org.junit.jupiter.api.Assertions.*;

class GenderCatalogTest {
    private final Texts.Language original = Texts.activeLanguage();

    @org.junit.jupiter.api.BeforeEach void useSpanish() { Texts.activate(Texts.Language.ES); }
    @org.junit.jupiter.api.AfterEach void restoreLanguage() { Texts.activate(original); }

    @Test void translatedChoicesKeepTheirStoredValues() {
        Texts.activate(Texts.Language.EN);
        assertEquals("Teacher", Role.TEACHER.displayLabel());
        assertEquals("Female", GenderCatalog.label("Femenino"));
        assertEquals("Human", SpeciesCatalog.forValue("Human").displayLabel());
        assertEquals("Spanish", NationalityCatalog.label("ES"));
        Texts.activate(Texts.Language.EU);
        assertEquals("Irakaslea", Role.TEACHER.displayLabel());
        assertEquals(Role.TEACHER, Role.fromDisplayLabel("Irakaslea"));
        assertEquals("Profesor", Role.TEACHER.toString());
        assertEquals("Emakumezkoa", GenderCatalog.label("Female"));
        assertEquals("Female", GenderCatalog.options("Female").get(2).value());
        assertEquals("Human", SpeciesCatalog.options("Gizakia").getFirst().english());
        assertEquals("ES", NationalityCatalog.search("Espainiar").getFirst().id());
    }

    @Test void offersAllGenderChoices() {
        var options = GenderCatalog.options(null);
        assertEquals(List.of("No registrado", "Masculino", "Femenino", "No binario", "Otro"),
                options.stream().map(GenderCatalog.Option::label).toList());
        assertNull(options.getFirst().value());
        assertEquals("Non-binary", options.get(3).value());
        assertEquals("Other", options.get(4).value());
    }

    @Test void localizesKnownValuesWithoutChangingStoredData() {
        assertEquals("No binario", GenderCatalog.label("Non-binary"));
        assertEquals("Otro", GenderCatalog.label("Other"));
        var options = GenderCatalog.options("no binario");
        assertEquals(5, options.size());
        assertEquals("no binario", options.get(3).value());
    }

    @Test void retainsUnrecognizedExistingValues() {
        var options = GenderCatalog.options("Genderfluid");
        assertEquals(6, options.size());
        assertEquals(new GenderCatalog.Option("Genderfluid", "Genderfluid"), options.getLast());
    }
}
