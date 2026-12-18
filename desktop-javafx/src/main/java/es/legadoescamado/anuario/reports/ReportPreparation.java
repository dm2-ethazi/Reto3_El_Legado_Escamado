package es.legadoescamado.anuario.reports;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.HttpCharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Reúne los datos del informe y comprueba que las fichas sigan siendo coherentes al terminar la lectura. */
public final class ReportPreparation {
    private static final int PAGE_SIZE = 100;
    private static final int DETAIL_CONCURRENCY = 4;
    private static final List<CharacterRepository.Sort> NAME_ORDER =
            List.of(new CharacterRepository.Sort(CharacterRepository.Field.NAME, true));

    private final CharacterRepository repository;

    public ReportPreparation(CharacterRepository repository) {
        this.repository = repository instanceof HttpCharacterRepository http ? http.withCurrentEndpoint() : repository;
    }

    public ReportData.Member individual(UUID id) throws InterruptedException, ExecutionException, Unavailable {
        return new ReportData.Member(detail(id));
    }

    public List<ReportData.Member> listing(CharacterRepository.Query filters, Consumer<String> progress)
            throws InterruptedException, ExecutionException, Unavailable {
        progress.accept("Recuperando personajes…");
        var first = scan(filters, progress);
        if (first.members().isEmpty()) return List.of();

        var summaries = first.members();
        var members = new ArrayList<ReportData.Member>();
        int fetched = 0;
        // Limita las peticiones simultáneas y recoge cada lote en el orden del listado.
        for (int offset = 0; offset < summaries.size(); offset += DETAIL_CONCURRENCY) {
            var batch = summaries.subList(offset, Math.min(offset + DETAIL_CONCURRENCY, summaries.size()));
            var pending = new ArrayList<CompletionStage<Optional<CharacterProfile>>>();
            try {
                for (var summary : batch) {
                    checkCancelled();
                    pending.add(summary.descripcion() != null
                            ? java.util.concurrent.CompletableFuture.completedFuture(Optional.of(summary))
                            : repository.loadDetail(summary.id()));
                }
                for (int i = 0; i < batch.size(); i++) {
                    var summary = batch.get(i);
                    var full = await(pending.get(i)).orElse(null);
                    if (!sameMember(summary, full)) throw changed();
                    members.add(new ReportData.Member(full));
                    progress.accept("Preparando descripciones · " + ++fetched + " de " + summaries.size());
                }
            } catch (ExecutionException failure) {
                throw new Unavailable("No se pudieron recuperar todas las descripciones.", failure);
            } finally {
                for (var request : pending) request.toCompletableFuture().cancel(true);
            }
        }

        progress.accept("Comprobando que el listado siga vigente…");
        // Repite la consulta para detectar altas, bajas o cambios ocurridos al cargar los detalles.
        var last = scan(filters, ignored -> {});
        if (!first.sourceRows().equals(last.sourceRows()) || first.members().size() != last.members().size()) {
            throw changed();
        }
        for (int i = 0; i < first.members().size(); i++) {
            if (!sameMember(first.members().get(i), last.members().get(i))
                    || !Objects.equals(first.members().get(i).descripcion(), last.members().get(i).descripcion())) {
                throw changed();
            }
        }
        members.sort(java.util.Comparator.comparing(ReportData.Member::profile, CharacterRepository.order(NAME_ORDER)));
        return List.copyOf(members);
    }

    private Scan scan(CharacterRepository.Query filters, Consumer<String> progress)
            throws InterruptedException, ExecutionException, Unavailable {
        var members = new ArrayList<CharacterProfile>();
        var sourceRows = new ArrayList<CharacterRepository.SourceRow>();
        var seen = new HashSet<UUID>();
        int total = -1;
        for (int index = 0; total < 0 || sourceRows.size() < total; index++) {
            checkCancelled();
            var query = new CharacterRepository.Query(filters.text(), filters.house(), filters.role(),
                    index, PAGE_SIZE, NAME_ORDER, filters.species(), filters.speciesMatch());
            var page = await(repository.search(query));
            if (index == 0) total = page.total();
            if (total < 0 || page.total() != total || page.sourceRows().size() != Math.min(PAGE_SIZE, total - sourceRows.size())) {
                throw changed();
            }
            // Cada ficha visible debe corresponder a una única fila de esta página de origen.
            var pageIds = new HashSet<UUID>();
            for (var row : page.sourceRows()) {
                if (row.id() == null || !seen.add(row.id())) throw changed();
                pageIds.add(row.id());
            }
            for (var profile : page.items()) {
                if (!pageIds.remove(profile.id()) || !MemberEligibility.isEligibleProfile(profile)) throw changed();
                members.add(profile);
            }
            sourceRows.addAll(page.sourceRows());
            progress.accept("Recuperando personajes · " + sourceRows.size() + " de " + total);
        }
        return new Scan(List.copyOf(members), List.copyOf(sourceRows));
    }

    private CharacterProfile detail(UUID id) throws InterruptedException, ExecutionException, Unavailable {
        checkCancelled();
        var profile = await(repository.loadDetail(id)).orElse(null);
        if (profile == null || !id.equals(profile.id()) || !MemberEligibility.isEligibleProfile(profile)) {
            throw new Unavailable("La ficha del personaje ya no está disponible.");
        }
        return profile;
    }

    private static boolean sameMember(CharacterProfile summary, CharacterProfile detail) {
        return detail != null && MemberEligibility.isEligibleProfile(detail)
                && summary.id().equals(detail.id()) && summary.nombre().equals(detail.nombre())
                && summary.house() == detail.house() && Objects.equals(summary.rol(), detail.rol())
                && Objects.equals(summary.especie(), detail.especie())
                && Objects.equals(HttpCharacterRepository.reportVersion(summary), HttpCharacterRepository.reportVersion(detail));
    }

    private static Unavailable changed() {
        return new Unavailable("El listado cambió o llegó incompleto. Vuelve a generar el informe.");
    }

    static void checkCancelled() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private static <T> T await(CompletionStage<T> stage) throws InterruptedException, ExecutionException {
        var request = stage.toCompletableFuture();
        try {
            return request.get();
        } catch (InterruptedException stopped) {
            request.cancel(true);
            throw stopped;
        }
    }

    private record Scan(List<CharacterProfile> members, List<CharacterRepository.SourceRow> sourceRows) {}

    public static final class Unavailable extends Exception {
        Unavailable(String message) { super(message); }
        Unavailable(String message, Throwable cause) { super(message, cause); }
    }
}
