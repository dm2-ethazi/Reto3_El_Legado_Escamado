package es.legadoescamado.anuario.characters;

import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;

/** Regla de lectura compartida por la ficha y los futuros informes. */
public final class StudentFacts {
    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private StudentFacts() {}

    public static Fact birth(CharacterProfile profile) {
        return profile.nacimientoConfirmado() == null ? provisional(profile.nacimiento())
                : new Fact(List.of(DATE.format(profile.nacimientoConfirmado())), Status.CONFIRMED);
    }

    public static Fact nationalities(CharacterProfile profile) {
        return profile.nacionalidadesConfirmadas().isEmpty() ? provisional(profile.nacionalidad())
                : new Fact(profile.nacionalidadesConfirmadas().stream().map(NationalityCatalog::label).toList(),
                        Status.CONFIRMED);
    }

    private static Fact provisional(String source) {
        return source == null || source.isBlank() ? new Fact(List.of(), Status.MISSING)
                : new Fact(List.of(source), Status.PROVISIONAL);
    }

    public enum Status { CONFIRMED, PROVISIONAL, MISSING }

    public record Fact(List<String> values, Status status) {
        public String reportText() {
            String text = String.join(", ", values);
            return switch (status) {
                case CONFIRMED -> text;
                case PROVISIONAL -> text + " (sin confirmar)";
                case MISSING -> "No registrado";
            };
        }
    }
}
