package es.legadoescamado.anuario.config;

import org.junit.jupiter.api.Test;

import java.util.PropertyResourceBundle;

import static org.junit.jupiter.api.Assertions.*;

class TextsTest {
    @Test void startsInSpanish() {
        assertEquals(Texts.Language.ES, Texts.activeLanguage());
        assertEquals("Inicio", Texts.tr("inicio"));
    }

    @Test void onlyLabelsChangeEvenWhenANameMatchesAnInterfaceString() {
        var query = new es.legadoescamado.anuario.characters.CharacterRepository.Query(
                "Inicio", null, 0, 10, java.util.List.of());
        assertEquals("Name: Inicio", es.legadoescamado.anuario.reports.ReportData.filters(query, Texts.bundle(Texts.Language.EN)));
        assertEquals("Izena: Inicio", es.legadoescamado.anuario.reports.ReportData.filters(query, Texts.bundle(Texts.Language.EU)));
        assertEquals("Nombre: Inicio", es.legadoescamado.anuario.reports.ReportData.filters(query));
    }

    @Test void translationsAreCompleteWithoutFallback() throws Exception {
        var spanish = Texts.bundle(Texts.Language.ES);
        for (var language : Texts.Language.values()) {
            String suffix = language == Texts.Language.ES ? "" : "_" + language.name().toLowerCase(java.util.Locale.ROOT);
            try (var stream = getClass().getResourceAsStream("/es/legadoescamado/anuario/ui/messages" + suffix + ".properties")) {
                byte[] bytes = stream.readAllBytes();
                var bundle = new PropertyResourceBundle(new java.io.ByteArrayInputStream(bytes));
                long entries = new String(bytes, java.nio.charset.StandardCharsets.UTF_8).lines()
                        .filter(line -> !line.isBlank() && !line.startsWith("#") && !line.startsWith("!")).count();
                assertEquals(entries, bundle.keySet().size(), "Duplicate key in " + language);
                assertEquals(spanish.keySet(), bundle.keySet());
                for (String key : bundle.keySet()) {
                    String value = bundle.getString(key);
                    assertFalse(value.isBlank(), key);
                    assertEquals(value, Texts.bundle(language).getString(key), key);
                    assertEquals(spanish.getString(key).replaceAll("[^%]", ""), value.replaceAll("[^%]", ""), key);
                }
            }
        }
        assertEquals("Settings", Texts.bundle(Texts.Language.EN).getString("configuracion"));
        assertEquals("Ezarpenak", Texts.bundle(Texts.Language.EU).getString("configuracion"));
    }
}
