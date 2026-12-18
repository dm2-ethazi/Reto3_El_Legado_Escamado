package es.legadoescamado.anuario.characters;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Define el acceso a la galería de cada personaje y las restricciones para importar o eliminar archivos. */
public interface MediaRepository {
    default boolean remote() { return false; }
    default boolean canDelete(Item item) { return item.id() != null && !item.id().equals(item.memberId()); }
    enum Kind { PROFILE, IMAGE, VIDEO }

    long IMAGE_LIMIT = 25L * 1024 * 1024;
    long VIDEO_LIMIT = 50L * 1024 * 1024;

    static long maximumBytes(Kind kind) {
        return kind == Kind.VIDEO ? VIDEO_LIMIT : IMAGE_LIMIT;
    }

    static String sizeHint(Kind kind) {
        return (maximumBytes(kind) / (1024 * 1024)) + " MiB";
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties("revision")
    record Item(UUID id, UUID memberId, Kind kind, String name, String reference,
                String mime, long bytes, String date, Long durationMillis, Long revision) {
        public Item(UUID id, UUID memberId, Kind kind, String name, String reference,
                    String mime, long bytes, String date, Long durationMillis) {
            this(id, memberId, kind, name, reference, mime, bytes, date, durationMillis, null);
        }
    }

    CompletionStage<List<Item>> findMedia(UUID memberId);
    CompletionStage<CharacterProfile> importMedia(UUID memberId, Kind kind,
                                                  List<Path> files, Long durationMillis);
    CompletionStage<CharacterProfile> deleteMedia(Item expected);
    CompletionStage<URI> content(Item item);
    CompletionStage<Void> download(Item item, Path destination, boolean replace);
}
