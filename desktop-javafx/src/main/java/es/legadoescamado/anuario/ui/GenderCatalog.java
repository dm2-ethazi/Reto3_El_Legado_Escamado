package es.legadoescamado.anuario.ui;

import java.util.List;
import static es.legadoescamado.anuario.config.Texts.tr;

/** Mantiene el valor exacto de la API junto a la etiqueta que muestra el selector de género. */
final class GenderCatalog {
    private GenderCatalog() {}

    record Option(String value, String label) {
        @Override public String toString() { return label; }
    }

    static String label(String stored) {
        if (stored == null || stored.isBlank()) return tr("no_registrado");
        return switch (stored.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "male", "masculino" -> tr("gender.male");
            case "female", "femenino" -> tr("gender.female");
            case "non-binary", "nonbinary", "non binary", "non_binary", "no binario", "no binaria" -> tr("gender.nonbinary");
            case "other", "otro", "otra" -> tr("gender.other");
            default -> stored;
        };
    }

    static List<Option> options(String stored) {
        var options = new java.util.ArrayList<>(List.of(
                new Option(null, tr("no_registrado")),
                new Option("Male", tr("gender.male")),
                new Option("Female", tr("gender.female")),
                new Option("Non-binary", tr("gender.nonbinary")),
                new Option("Other", tr("gender.other"))));
        // Conserva el valor recibido de la API hasta que se elija otra opción.
        var current = new Option(stored, label(stored));
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).label().equals(current.label())) {
                options.set(i, current);
                return List.copyOf(options);
            }
        }
        options.add(current);
        return List.copyOf(options);
    }

}
