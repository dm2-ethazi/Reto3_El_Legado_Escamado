package es.legadoescamado.anuario.characters;

import org.junit.jupiter.api.Test;

import java.text.Collator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SpeciesCatalogTest {
    @Test
    void loadsTheAgreedCategoriesInSpanishOrderWithSpecialOptionsLast() {
        var options = SpeciesCatalog.options("");
        assertEquals(16, options.size());
        assertEquals(16, options.stream().map(SpeciesCatalog.Entry::id).distinct().count());
        assertEquals(List.of(SpeciesCatalog.UNSPECIFIED, SpeciesCatalog.OTHER), options.subList(14, 16));
        var categories = options.subList(0, 14);
        assertEquals(Map.ofEntries(
                Map.entry("Humano", "Human"),
                Map.entry("Hombre lobo", "Human (werewolf)"),
                Map.entry("Gigante", "Giant"),
                Map.entry("Semigigante", "Half-human/half-giant"),
                Map.entry("Centauro", "Centaur"),
                Map.entry("Veela", "Veela"),
                Map.entry("Semiveela", "Half-human/half-Veela"),
                Map.entry("Humano con ascendencia veela (1/4)", "Part-human/quarter-Veela"),
                Map.entry("Humano con ascendencia veela (1/8)", "Part-human/one-eighth-Veela"),
                Map.entry("Duende", "Goblin"),
                Map.entry("Semiduende", "Part-human/part-goblin"),
                Map.entry("Vampiro", "Vampire"),
                Map.entry("Semivampiro", "Half-vampire/half-human"),
                Map.entry("Fantasma", "Human (formerly), Ghost")),
                categories.stream().collect(Collectors.toMap(SpeciesCatalog.Entry::label, SpeciesCatalog.Entry::english)));
        var labels = categories.stream().map(SpeciesCatalog.Entry::label).toList();
        assertEquals(labels.stream().sorted(Collator.getInstance(Locale.forLanguageTag("es"))).toList(), labels);
    }

    @Test
    void resolvesKnownValuesExactlyAndKeepsUnknownValuesForDisplay() {
        assertEquals("Humano", SpeciesCatalog.label("Human"));
        assertEquals("Humano", SpeciesCatalog.label(" Humans "));
        assertEquals("Hombre lobo", SpeciesCatalog.label("Human (Werewolf)"));
        assertEquals("Semigigante", SpeciesCatalog.label("Part-human/part-giant"));
        assertEquals("Fantasma", SpeciesCatalog.label("Ghost (formerly Human)"));
        assertEquals("Duende", SpeciesCatalog.label("Goblins"));
        assertEquals("No especificada", SpeciesCatalog.label(null));
        assertEquals("No especificada", SpeciesCatalog.label(" "));
        for (String value : List.of("Human (Obscurial)", "Human (Maledictus affliction; originally), Snake", "Human or giant")) {
            assertEquals(SpeciesCatalog.OTHER, SpeciesCatalog.forValue(value));
            assertEquals(value, SpeciesCatalog.label(value));
        }
    }

    @Test
    void searchesByLabelOrReferenceAndValidatesCustomValues() {
        assertTrue(labels("HÚMANO").contains("Humano"));
        assertTrue(labels("HUMAN").contains("Humano"));
        assertEquals(List.of("Gigante", "Semigigante", "No especificada", "Otra"), labels("gigante"));
        assertEquals(List.of("Hombre lobo", "No especificada", "Otra"), labels("WEREWOLF"));
        assertEquals(List.of("Fantasma", "No especificada", "Otra"), labels("ghost"));
        assertEquals("Linaje ártico (mixto) / A-B", SpeciesCatalog.customValue(" Linaje ártico (mixto) / A-B "));
        assertEquals(60, SpeciesCatalog.customValue("á".repeat(60)).length());
        for (String invalid : List.of("", "   ", "á".repeat(61), "Otra", "No especificáda", "Humans")) {
            assertThrows(IllegalArgumentException.class, () -> SpeciesCatalog.customValue(invalid));
        }
    }

    private List<String> labels(String query) {
        return SpeciesCatalog.options(query).stream().map(SpeciesCatalog.Entry::label).toList();
    }

    @Test
    void validatesAnExactSearchWithoutReplacingTheStoredDenomination() {
        assertEquals("Humans", SpeciesCatalog.exactSearchValue("  Humans  "));
        assertEquals("Linaje ártico / mixto, (A)", SpeciesCatalog.exactSearchValue("Linaje ártico / mixto, (A)"));
        for (String invalid : List.of(" ", "á".repeat(61), "Otra", "No especificada", "Todas las especies", "null")) {
            assertThrows(IllegalArgumentException.class, () -> SpeciesCatalog.exactSearchValue(invalid));
        }
    }
}
