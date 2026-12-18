package es.legadoescamado.anuario.characters;

import static es.legadoescamado.anuario.config.Texts.tr;

import com.fasterxml.jackson.core.type.TypeReference;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Ofrece especies del catálogo y permite conservar valores personalizados en fichas y filtros. */
public final class SpeciesCatalog {
    public static final Entry UNSPECIFIED = new Entry("unspecified", "No especificada", null, List.of());
    public static final Entry OTHER = new Entry("other", "Otra", null, List.of());
    private static final int MAX_LENGTH = 60;
    private static final List<Entry> SPECIES = CatalogResources.load("especies.json", new TypeReference<List<Entry>>() {})
            .stream()
            .sorted(Comparator.comparing(Entry::label, Collator.getInstance(Locale.forLanguageTag("es"))))
            .toList();

    private SpeciesCatalog() {}

    public static List<Entry> options(String query) {
        String term = normalize(query);
        var matches = new ArrayList<Entry>();
        SPECIES.stream().filter(entry -> normalize(entry.displayLabel()).contains(term)
                || entry.names().anyMatch(name -> normalize(name).contains(term)))
                .forEach(matches::add);
        matches.add(UNSPECIFIED);
        matches.add(OTHER);
        return List.copyOf(matches);
    }

    public static Entry forValue(String stored) {
        if (stored == null || stored.isBlank()) return UNSPECIFIED;
        String term = normalize(stored);
        return SPECIES.stream().filter(entry -> entry.names().anyMatch(name -> normalize(name).equals(term)))
                .findFirst().orElse(OTHER);
    }

    public static String label(String stored) {
        var entry = forValue(stored);
        return entry.equals(OTHER) ? stored : entry.label();
    }

    public static String customValue(String input) {
        String value = checkedLength(input);
        var entry = forValue(value);
        if (!entry.equals(OTHER)) {
            throw new IllegalArgumentException(tr("speciesChoose").formatted(entry.label()));
        }
        if (normalize(value).equals(normalize(OTHER.label())) || normalize(value).equals(normalize(UNSPECIFIED.label()))) {
            throw new IllegalArgumentException(tr("speciesRequired"));
        }
        return value;
    }

    public static String exactSearchValue(String input) {
        String value = checkedLength(input);
        String term = normalize(value);
        if (term.equals("null") || term.equals("todas las especies")
                || term.equals(normalize(OTHER.label())) || term.equals(normalize(UNSPECIFIED.label()))) {
            throw new IllegalArgumentException(tr("speciesExact"));
        }
        return value;
    }

    private static String checkedLength(String input) {
        String value = input.strip();
        if (value.isEmpty() || value.codePointCount(0, value.length()) > MAX_LENGTH) {
            throw new IllegalArgumentException(tr("speciesLength"));
        }
        return value;
    }

    private static String normalize(String text) {
        return SearchText.normalize(text.strip());
    }

    public record Entry(String id, String label, String english, List<String> variants) {
        public Entry {
            variants = List.copyOf(variants);
        }

        public String displayLabel() {
            return english == null ? label : tr("species." + id);
        }

        private Stream<String> names() {
            return Stream.concat(Stream.of(label, english), variants.stream());
        }

        @Override public String toString() { return label; }
    }
}
