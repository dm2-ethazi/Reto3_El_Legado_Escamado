package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import java.text.Collator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Relaciona los nombres que se muestran en el selector con los valores que acepta la API. */
public final class NationalityCatalog {
    private NationalityCatalog() {}

    private static final class Data {
        private static final List<Entry> ENTRIES = load("nacionalidades.json").stream()
                .sorted(java.util.Comparator.comparing(Entry::label, Collator.getInstance(Locale.forLanguageTag("es"))))
                .toList();
    }

    private static final class HistoricalLabels {
        private static final Map<String, Entry> BY_ID = load("nacionalidades-historicas.json").stream()
                .collect(Collectors.toUnmodifiableMap(Entry::id, Function.identity()));
    }

    public static List<Entry> search(String query) {
        String term = SearchText.normalize(query.strip());
        return Data.ENTRIES.stream().filter(entry -> entry.contains(term)
                || SearchText.normalize(entry.id()).equals(term)).toList();
    }

    public static String label(String id) {
        for (Entry entry : Data.ENTRIES) {
            if (entry.id().equals(id)) return entry.displayLabel();
        }
        Entry entry = HistoricalLabels.BY_ID.get(id);
        return entry == null ? id : entry.label();
    }

    public static boolean matches(String stored, Entry candidate) {
        return candidate.id().equalsIgnoreCase(stored) || candidate.matchesExactly(stored);
    }

    static String apiValue(String selected) {
        return Data.ENTRIES.stream().filter(entry -> entry.id().equals(selected))
                .findFirst().map(Entry::label).orElse(selected);
    }

    private static List<Entry> load(String resource) {
        return CatalogResources.load(resource, new TypeReference<List<Entry>>() {});
    }

    @JsonIgnoreProperties("area")
    public record Entry(String id, String english, String label) {
        public String displayLabel() {
            return id.isEmpty() || english == null ? label
                    : es.legadoescamado.anuario.config.Texts.tr("nationality." + id);
        }

        public boolean matches(String query) {
            return contains(SearchText.normalize(query.strip()));
        }

        private boolean contains(String term) {
            return SearchText.normalize(displayLabel()).contains(term) || SearchText.normalize(label).contains(term) || SearchText.normalize(english).contains(term);
        }

        public boolean matchesExactly(String query) {
            String term = SearchText.normalize(query.strip());
            return SearchText.normalize(label).equals(term) || SearchText.normalize(english).equals(term);
        }

        @Override public String toString() { return label; }
    }
}
