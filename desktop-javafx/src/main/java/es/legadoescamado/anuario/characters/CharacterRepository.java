package es.legadoescamado.anuario.characters;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Define las consultas paginadas y las operaciones de edición comunes al anuario local y al remoto. */
public interface CharacterRepository {
    CompletionStage<Page> search(Query query);

    /** Devuelve páginas de la tabla tras aplicar las reglas de admisión de la comunidad. */
    default CompletionStage<Page> searchMembers(Query query) {
        return search(query);
    }

    default CompletionStage<Optional<CharacterProfile>> findById(UUID id) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Consulta individual no configurada"));
    }

    /** Carga la ficha y conserva la referencia del error HTTP si el servidor la proporciona. */
    default CompletionStage<Optional<CharacterProfile>> loadDetail(UUID id) {
        return findById(id);
    }

    default CompletionStage<CharacterProfile> save(CharacterProfile profile) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Guardado no configurado"));
    }

    default CompletionStage<Void> delete(UUID id) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Baja no configurada"));
    }

    default CompletionStage<CharacterProfile> update(CharacterProfile original, CharacterProfile edited) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Edición no configurada"));
    }

    default CompletionStage<Void> delete(CharacterProfile original) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Baja no configurada"));
    }

    static Comparator<CharacterProfile> order(List<Sort> fields) {
        var collator = Collator.getInstance(Locale.forLanguageTag("es"));
        collator.setStrength(Collator.PRIMARY);
        Comparator<CharacterProfile> order = (left, right) -> 0;
        for (var sort : fields) {
            Comparator<CharacterProfile> column = Comparator.comparing(profile -> switch (sort.field()) {
                case NAME -> profile.nombre();
                case HOUSE -> profile.house().label();
                case SPECIES -> SpeciesCatalog.label(profile.especie());
                case ROLE -> profile.rol();
            }, Comparator.nullsLast(sort.ascending() ? collator : collator.reversed()));
            order = order.thenComparing(column);
        }
        return order.thenComparing(CharacterProfile::nombre, collator).thenComparing(CharacterProfile::id);
    }

    enum Field { NAME, HOUSE, SPECIES, ROLE }

    record Sort(Field field, boolean ascending) {}

    enum SpeciesMatch { EXACT, CATALOG, UNSPECIFIED }

    // La interfaz y el repositorio numeran las páginas desde cero, independientemente de la API.
    record Query(String text, CharacterProfile.House house, MemberEligibility.Role role,
                 int page, int size, List<Sort> sort, String species, SpeciesMatch speciesMatch) {
        public Query(String text, CharacterProfile.House house, MemberEligibility.Role role,
                     int page, int size, List<Sort> sort, String species) {
            this(text, house, role, page, size, sort, species, SpeciesMatch.EXACT);
        }
        public Query(String text, CharacterProfile.House house, MemberEligibility.Role role,
                     int page, int size, List<Sort> sort) {
            this(text, house, role, page, size, sort, null);
        }
        public Query(String text, CharacterProfile.House house, int page, int size, List<Sort> sort) {
            this(text, house, null, page, size, sort);
        }
        public Query {
            if (page < 0 || size < 1) {
                throw new IllegalArgumentException("Página o tamaño no válido");
            }
            text = text == null ? "" : text.strip();
            sort = List.copyOf(sort);
            species = species == null || species.isBlank() ? null : species.strip();
        }

        public boolean hasSpeciesFilter() {
            return species != null || speciesMatch == SpeciesMatch.UNSPECIFIED;
        }
    }

    /** Las filas de origen incluyen los perfiles descartados por el filtro local de admisión. */
    record SourceRow(UUID id, Integer version) {}

    record Page(List<CharacterProfile> items, int total, List<SourceRow> sourceRows) {
        public Page(List<CharacterProfile> items, int total) {
            this(items, total, items.stream().map(profile -> new SourceRow(profile.id(), null)).toList());
        }

        public Page {
            items = List.copyOf(items);
            sourceRows = List.copyOf(sourceRows);
        }
    }
}
