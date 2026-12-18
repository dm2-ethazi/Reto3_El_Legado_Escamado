package es.legadoescamado.anuario.reports;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.StudentFacts;

import java.util.StringJoiner;

/** Expone los datos de las fichas y los filtros mediante los métodos de lectura que usan las plantillas. */
public final class ReportData {
    private ReportData() {}

    public record Member(CharacterProfile profile) {
        public String getName() { return profile.nombre(); }
        public String getHouse() { return profile.house().label(); }
        public String getRole() { return value(profile.rol()); }
        public String getSpecies() { return value(SpeciesCatalog.label(profile.especie())); }
        public String getDescription() { return value(profile.descripcion()); }
        public String getBirth() { return StudentFacts.birth(profile).reportText(); }
        public String getNationality() {
            var fact = StudentFacts.nationalities(profile);
            return fact.status() == StudentFacts.Status.CONFIRMED
                    ? String.join("\n", fact.values()) : fact.reportText();
        }
        public String getGender() { return value(profile.genero()); }
        public String getPatronus() {
            return magicValue(profile.magia() == null ? null : profile.magia().patronus());
        }
        public String getWands() {
            return magicValue(profile.magia() == null ? null : String.join("\n", profile.magia().varitas()));
        }

        private String magicValue(String text) {
            if (text == null || text.isBlank()) {
                return switch (profile.magicRead()) {
                    case OMITTED -> "Complemento omitido por la API";
                    case PARTIAL -> "Sin confirmar (respuesta parcial)";
                    case ABSENT, COMPLETE -> value(text);
                };
            }
            return text;
        }
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "No registrado" : text;
    }

    public static String filters(CharacterRepository.Query query) {
        return filters(query, es.legadoescamado.anuario.config.Texts.spanish());
    }

    public static String filters(CharacterRepository.Query query, java.util.ResourceBundle labels) {
        var filters = new StringJoiner("   ·   ");
        if (!query.text().isEmpty()) filters.add(labels.getString("nombre") + ": " + query.text());
        if (query.house() != null) filters.add(labels.getString("casa") + ": " + query.house().label());
        if (query.role() != null) filters.add(labels.getString("rol") + ": " + query.role());
        if (query.hasSpeciesFilter()) {
            filters.add(labels.getString("especie") + ": " + (query.speciesMatch() == CharacterRepository.SpeciesMatch.UNSPECIFIED
                    ? labels.getString("unspecified") : SpeciesCatalog.label(query.species())));
        }
        return filters.length() == 0 ? labels.getString("allMembers") : filters.toString();
    }
}
