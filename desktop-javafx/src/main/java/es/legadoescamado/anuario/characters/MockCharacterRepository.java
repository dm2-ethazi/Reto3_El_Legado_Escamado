package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.AppLog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import es.legadoescamado.anuario.characters.CharacterProfile.Magia;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.Map;

import static es.legadoescamado.anuario.characters.SearchText.normalize;

/** Combina las fichas de demostración con los cambios guardados en disco para usar el anuario sin servidor. */
public final class MockCharacterRepository implements CharacterRepository, MagicRepository, LocationRepository, MediaRepository {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path store;
    private CompletableFuture<Data> profiles;

    public MockCharacterRepository() {
        this(null);
    }

    public MockCharacterRepository(Path store) {
        this.store = store == null ? null : store.toAbsolutePath();
    }

    private Data readProfiles() {
        try (var stream = MockCharacterRepository.class.getResourceAsStream("/demo/personajes.json")) {
            var seed = new ArrayList<CharacterProfile>();
            if (stream != null) seed.addAll(mapper.readValue(stream, new TypeReference<List<CharacterProfile>>() {}));
            try (var staff = getClass().getResourceAsStream("/demo/personal-hogwarts.json")) {
                if (staff != null) seed.addAll(mapper.readValue(staff, new TypeReference<List<CharacterProfile>>() {}));
            }
            var changes = new LinkedHashMap<UUID, CharacterProfile>();
            var deleted = new HashSet<UUID>();
            if (store != null && Files.exists(store)) {
                for (var row : mapper.readValue(store.toFile(), new TypeReference<List<ObjectNode>>() {})) {
                    var marker = row.remove("baja_local");
                    var saved = mapper.treeToValue(row, CharacterProfile.class);
                    changes.put(saved.id(), saved);
                    if (marker != null && marker.asBoolean()) deleted.add(saved.id());
                }
            }
            return new Data(seed.stream().map(MockCharacterRepository::completeDemoProfile).toList(), changes, deleted);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static CharacterProfile completeDemoProfile(CharacterProfile profile) {
        if ("a1300000-0000-4000-8000-000000000108".equals(profile.id().toString())) {
            var media = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            media.putArray("imagenes").add("/demo/media/Cartel del anuario.png")
                    .add("/images/backgrounds/castillo-pergamino.png");
            media.putArray("videos").add("/demo/media/Anuario.mp4").add("/demo/media/Prueba de color.mp4");
            return profile.withMedia("/demo/media/Retrato ilustrado.png", media);
        }
        if ("a1300000-0000-4000-8000-000000000109".equals(profile.id().toString())) {
            var media = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            media.putArray("videos").add("/demo/media/Anuario.mp4");
            return profile.withMedia(profile.fotografia(), media);
        }
        if (profile.ubicacionMuggle() == null) {
            var location = switch (profile.id().toString()) {
                case "a1300000-0000-4000-8000-000000000101" -> new CharacterProfile.Ubicacion(
                        new java.math.BigDecimal("55.948770"), new java.math.BigDecimal("-3.200450"), "Castillo de Edimburgo");
                case "a1300000-0000-4000-8000-000000000102" -> new CharacterProfile.Ubicacion(
                        new java.math.BigDecimal("48.858547"), new java.math.BigDecimal("2.294524"), "Torre Eiffel, París");
                default -> null;
            };
            if (location != null) return profile.withLocation(location);
        }
        // Las fichas guardadas por el usuario tienen prioridad sobre este ejemplo de demostración.
        if ("a1300000-0000-4000-8000-000000000001".equals(profile.id().toString()) && profile.magia() != null) {
            String history = profile.magia().historia() + "\n\n"
                    + "En una segunda sesión ficticia, el grupo anotó observaciones en su cuaderno: "
                    + "«La precisión importa tanto como la intención». Compararon símbolos como & y <, "
                    + "revisaron sus notas y prepararon una lectura conjunta para el anuario.";
            return profile.withMagic(profile.magia().withHistory(history));
        }
        return profile;
    }

    private synchronized CompletableFuture<Data> profiles() {
        if (profiles == null || profiles.isCompletedExceptionally()) {
            profiles = CompletableFuture.supplyAsync(this::readProfiles);
        }
        return profiles;
    }

    @Override
    public CompletionStage<Optional<CharacterProfile>> findById(UUID id) {
        return profiles().thenApplyAsync(data -> snapshot(data).stream()
                .filter(profile -> profile.id().equals(id))
                .filter(MemberEligibility::isEligibleProfile)
                .findFirst());
    }

    @Override
    public CompletionStage<Page> search(Query query) {
        return profiles().thenApplyAsync(data -> {
            String needle = normalize(query.text());
            var filtered = snapshot(data).stream()
                    .filter(MemberEligibility::isEligibleProfile)
                    .filter(profile -> query.house() == null || profile.house() == query.house())
                    .filter(profile -> query.role() == null || query.role() == MemberEligibility.Role.fromLabel(profile.rol()))
                    .filter(profile -> matchesSpecies(query, profile.especie()))
                    .filter(profile -> normalize(profile.nombre()).contains(needle))
                    .sorted(CharacterRepository.order(query.sort()))
                    .toList();
            int start = (int) Math.min((long) query.page() * query.size(), filtered.size());
            int end = (int) Math.min((long) start + query.size(), filtered.size());
            return new Page(filtered.subList(start, end), filtered.size());
        });
    }

    private static boolean matchesSpecies(Query query, String value) {
        if (!query.hasSpeciesFilter()) return true;
        return switch (query.speciesMatch()) {
            case EXACT -> query.species().equalsIgnoreCase(value);
            case CATALOG -> query.species().equals(SpeciesCatalog.forValue(value).english());
            case UNSPECIFIED -> SpeciesCatalog.forValue(value).equals(SpeciesCatalog.UNSPECIFIED);
        };
    }

    @Override
    public CompletionStage<CharacterProfile> save(CharacterProfile profile) {
        return AppLog.observe("Demo", "Alta de personaje",
                profiles().thenApplyAsync(data -> saveStudent(data, profile)));
    }

    @Override
    public CompletionStage<Void> delete(UUID id) {
        return AppLog.observe("Demo", "Eliminación de personaje",
                profiles().thenAcceptAsync(data -> deleteMember(data, id, null)));
    }

    @Override
    public CompletionStage<Void> delete(CharacterProfile original) {
        return AppLog.observe("Demo", "Eliminación de personaje",
                profiles().thenAcceptAsync(data -> deleteMember(data, original.id(), original)));
    }

    @Override
    public CompletionStage<CharacterProfile> update(CharacterProfile original, CharacterProfile edited) {
        return AppLog.observe("Demo", "Modificación de personaje",
                profiles().thenApplyAsync(data -> updateMember(data, original, edited)));
    }

    private synchronized CharacterProfile updateMember(Data data, CharacterProfile original, CharacterProfile edited) {
        var current = requireMember(data, original.id());
        if (!original.id().equals(edited.id())
                || !current.equals(original.withMagic(current.magia()).withLocation(current.ubicacionMuggle())
                        .withMedia(current.fotografia(), current.multimedia()))) {
            throw new MagicException(Failure.CONFLICT);
        }
        return save(data, edited.withMagic(current.magia()).withLocation(current.ubicacionMuggle())
                .withMedia(current.fotografia(), current.multimedia()));
    }

    private synchronized void deleteMember(Data data, UUID id, CharacterProfile original) {
        var current = requireMember(data, id);
        if (original != null && !current.equals(original)) throw new MagicException(Failure.CONFLICT);
        var changes = new LinkedHashMap<>(data.changes());
        var deleted = new HashSet<>(data.deleted());
        changes.put(id, current);
        deleted.add(id);
        if (store != null) write(changes, deleted);
        data.changes().put(id, current);
        data.deleted().add(id);
    }

    @Override
    public CompletionStage<Optional<Magia>> findMagic(UUID id) {
        return profiles().thenApplyAsync(data -> Optional.ofNullable(requireMember(data, id).magia()));
    }

    @Override
    public CompletionStage<Magia> createMagic(UUID id) {
        return AppLog.observe("Demo", "Creación de Magia XML",
                profiles().thenApplyAsync(data -> writeMagic(data, id, null, new Magia(null, List.of(), null))));
    }

    @Override
    public CompletionStage<Magia> updateMagic(UUID id, Magia original, Magia edited) {
        var task = profiles().thenApplyAsync(data -> {
            Objects.requireNonNull(original, "Falta la ficha XML original");
            Objects.requireNonNull(edited, "Falta la ficha XML editada").validateChangesFrom(original);
            return writeMagic(data, id, original, edited);
        });
        return AppLog.observe("Demo", "Modificación de Magia XML", task);
    }

    @Override
    public CompletionStage<Void> deleteMagic(UUID id, Magia original) {
        return AppLog.observe("Demo", "Eliminación de Magia XML",
                profiles().thenAcceptAsync(data -> writeMagic(data, id,
                        Objects.requireNonNull(original, "Falta la ficha XML original"), null)));
    }

    private CharacterProfile requireMember(Data data, UUID id) {
        if (id == null) throw new IllegalArgumentException("Falta el UUID del miembro.");
        return snapshot(data).stream().filter(profile -> profile.id().equals(id))
                .filter(MemberEligibility::isEligibleProfile).findFirst()
                .orElseThrow(() -> new MagicException(Failure.STUDENT_MISSING));
    }

    private synchronized Magia writeMagic(Data data, UUID id, Magia original, Magia edited) {
        var current = requireMember(data, id);
        if (!Objects.equals(current.magia(), original)) throw new MagicException(Failure.CONFLICT);
        save(data, current.withMagic(edited));
        return edited;
    }

    private synchronized CharacterProfile saveStudent(Data data, CharacterProfile profile) {
        if (data.deleted().contains(profile.id())) throw new MagicException(Failure.STUDENT_MISSING);
        var current = data.changes().get(profile.id());
        if (current == null) {
            current = data.seed().stream().filter(value -> value.id().equals(profile.id())).findFirst().orElse(null);
        }
        return save(data, current == null ? profile : profile.withMagic(current.magia()).withLocation(current.ubicacionMuggle())
                .withMedia(current.fotografia(), current.multimedia()));
    }

    @Override public CompletionStage<List<Item>> findMedia(UUID id) {
        return profiles().thenApplyAsync(data -> mediaItems(requireMember(data, id)));
    }

    @Override public CompletionStage<CharacterProfile> importMedia(UUID id, Kind kind,
                                                                    List<Path> files, Long durationMillis) {
        var sources = List.copyOf(files);
        var task = profiles().thenApplyAsync(data -> {
            if (store == null || sources.isEmpty() || (kind != Kind.IMAGE && sources.size() != 1)) {
                throw new IllegalArgumentException("La selección de archivos no es válida.");
            }
            requireMember(data, id);
            var imported = new ArrayList<Item>();
            boolean committed = false;
            try {
                for (Path source : sources) {
                    if (!Files.isRegularFile(source)) throw new IOException("El archivo no está disponible.");
                    long bytes = Files.size(source);
                    if (bytes == 0) throw new IOException("El archivo está vacío.");
                    if (bytes > MediaRepository.maximumBytes(kind)) {
                        throw new IOException("Selecciona un archivo de hasta " + MediaRepository.sizeHint(kind) + ".");
                    }
                    UUID mediaId = UUID.randomUUID();
                    String mime = kind == Kind.VIDEO ? "video/mp4" : LocalMediaFiles.imageMime(source);
                    Long realDuration = kind == Kind.VIDEO ? LocalMediaFiles.videoDuration(source) : null;
                    if (kind == Kind.VIDEO && (durationMillis == null || durationMillis <= 0 || durationMillis > 60_000)) {
                        throw new IOException("El vídeo debe ser reproducible y durar como máximo 60 segundos.");
                    }
                    imported.add(new Item(mediaId, id, kind, source.getFileName().toString(),
                            LocalMediaFiles.copy(store, source, mediaId, mime), mime, bytes,
                            java.time.Instant.now().toString(), realDuration));
                }
                var saved = attachMedia(data, id, kind, imported);
                committed = true;
                return saved;
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            } finally {
                if (!committed) imported.forEach(item -> LocalMediaFiles.remove(store, item.reference()));
            }
        });
        return AppLog.observe("Demo", "Importación multimedia", task);
    }

    private synchronized CharacterProfile attachMedia(Data data, UUID id, Kind kind,
                                                      List<Item> imported) {
        var member = requireMember(data, id);
        var media = mediaCopy(member);
        ArrayNode managed = media.withArray("recursos");
        String old = member.fotografia();
        if (kind == Kind.PROFILE) {
            rememberOriginal(media, old);
            removeManaged(managed, old);
        }
        imported.forEach(item -> managed.add(mapper.valueToTree(item)));
        var saved = save(data, member.withMedia(kind == Kind.PROFILE ? imported.getFirst().reference() : old, media));
        if (kind == Kind.PROFILE) LocalMediaFiles.remove(store, old);
        return saved;
    }

    @Override public CompletionStage<CharacterProfile> deleteMedia(Item expected) {
        return AppLog.observe("Demo", "Eliminación multimedia",
                profiles().thenApplyAsync(data -> removeMedia(data, expected)));
    }

    @Override public boolean canDelete(Item item) {
        return MediaRepository.super.canDelete(item)
                && (item.kind() != Kind.PROFILE || item.reference().startsWith("media:"));
    }

    private synchronized CharacterProfile removeMedia(Data data, Item expected) {
        var member = requireMember(data, expected.memberId());
        if (!canDelete(expected) || !mediaItems(member).contains(expected)) throw new MagicException(Failure.CONFLICT);
        var media = mediaCopy(member);
        removeManaged(media.withArray("recursos"), expected.reference());
        if (expected.kind() != Kind.PROFILE) {
            ArrayNode legacy = media.withArray(expected.kind() == Kind.IMAGE ? "imagenes" : "videos");
            for (int i = legacy.size() - 1; i >= 0; i--) {
                var entry = legacy.get(i);
                if (expected.reference().equals(entry.isTextual() ? entry.asText() : entry.path("reference").asText())) legacy.remove(i);
            }
        }
        var saved = save(data, member.withMedia(expected.kind() == Kind.PROFILE
                ? media.path("imagen_original").asText(null) : member.fotografia(), media));
        if (store != null) LocalMediaFiles.remove(store, expected.reference());
        return saved;
    }

    @Override public CompletionStage<java.net.URI> content(Item item) {
        return profiles().thenApplyAsync(data -> {
            if (!mediaItems(requireMember(data, item.memberId())).contains(item)) throw new MagicException(Failure.CONFLICT);
            var uri = LocalMediaFiles.resolve(store == null ? LocalMediaFiles.defaultMemberStore() : store, item.reference());
            if (uri == null || ("file".equals(uri.getScheme()) && !Files.isRegularFile(Path.of(uri)))) {
                throw new IllegalStateException("El archivo ya no está disponible.");
            }
            return uri;
        });
    }

    @Override public CompletionStage<Void> download(Item item, Path destination, boolean replace) {
        var task = content(item).thenAcceptAsync(uri -> {
            try {
                var temporary = Files.createTempFile(destination.toAbsolutePath().getParent(), "descarga-", ".tmp");
                try {
                    try (var input = uri.toURL().openStream()) {
                        Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
                    }
                    if (replace) Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
                    else Files.move(temporary, destination);
                } finally { Files.deleteIfExists(temporary); }
            } catch (IOException error) { throw new UncheckedIOException(error); }
        });
        return AppLog.observe("Demo", "Descarga multimedia", task);
    }

    private ObjectNode mediaCopy(CharacterProfile member) {
        return member.multimedia() instanceof ObjectNode media ? media.deepCopy() : mapper.createObjectNode();
    }

    private static void rememberOriginal(ObjectNode media, String reference) {
        if (reference != null && !reference.startsWith("media:") && !media.has("imagen_original")) {
            media.put("imagen_original", reference);
        }
    }

    private static void removeManaged(ArrayNode managed, String reference) {
        for (int i = managed.size() - 1; i >= 0; i--) {
            if (managed.get(i).path("reference").asText().equals(reference)) managed.remove(i);
        }
    }

    private List<Item> mediaItems(CharacterProfile member) {
        var result = new ArrayList<Item>();
        var media = mediaCopy(member);
        for (var entry : media.path("recursos")) {
            var item = mapper.convertValue(entry, Item.class);
            if (member.id().equals(item.memberId())) result.add(item);
        }
        if (member.fotografia() != null && !member.fotografia().startsWith("media:")) {
            result.add(legacy(member, Kind.PROFILE, member.fotografia()));
        }
        for (var image : media.path("imagenes")) {
            if (image.isTextual()) result.add(legacy(member, Kind.IMAGE, image.asText()));
            else if (image.isObject()) {
                var item = mapper.convertValue(image, Item.class);
                if (member.id().equals(item.memberId()) && item.kind() == Kind.IMAGE) result.add(item);
            }
        }
        for (var video : media.path("videos")) if (video.isTextual()) result.add(legacy(member, Kind.VIDEO, video.asText()));
        return result.stream().distinct().toList();
    }

    private static Item legacy(CharacterProfile member, Kind kind, String reference) {
        var id = UUID.nameUUIDFromBytes((member.id() + ":" + kind + ":" + reference)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String name = reference.substring(reference.lastIndexOf('/') + 1);
        String mime = kind == Kind.VIDEO ? "video/mp4" : reference.endsWith(".png") ? "image/png" : "image/jpeg";
        return new Item(id, member.id(), kind, name, reference, mime, 0, null,
                reference.startsWith("/demo/media/") && kind == Kind.VIDEO ? 2000L : null);
    }

    @Override
    public CompletionStage<Optional<CharacterProfile.Ubicacion>> findLocation(UUID id) {
        return profiles().thenApplyAsync(data -> Optional.ofNullable(requireMember(data, id).ubicacionMuggle()));
    }

    @Override
    public CompletionStage<CharacterProfile.Ubicacion> saveLocation(UUID id, CharacterProfile.Ubicacion expected,
                                                                   CharacterProfile.Ubicacion value) {
        return AppLog.observe("Demo", "Actualización GPS",
                profiles().thenApplyAsync(data -> writeLocation(data, id, expected, Objects.requireNonNull(value))));
    }

    @Override
    public CompletionStage<Void> deleteLocation(UUID id, CharacterProfile.Ubicacion expected) {
        return AppLog.observe("Demo", "Eliminación GPS",
                profiles().thenAcceptAsync(data -> writeLocation(data, id, Objects.requireNonNull(expected), null)));
    }

    private synchronized CharacterProfile.Ubicacion writeLocation(Data data, UUID id,
            CharacterProfile.Ubicacion expected, CharacterProfile.Ubicacion value) {
        var current = requireMember(data, id);
        if (!Objects.equals(current.ubicacionMuggle(), expected)) throw new MagicException(Failure.CONFLICT);
        save(data, current.withLocation(value));
        return value;
    }

    private synchronized List<CharacterProfile> snapshot(Data data) {
        var merged = new LinkedHashMap<UUID, CharacterProfile>();
        data.seed().forEach(profile -> merged.put(profile.id(), profile));
        merged.putAll(data.changes());
        merged.keySet().removeAll(data.deleted());
        return List.copyOf(merged.values());
    }

    private synchronized CharacterProfile save(Data data, CharacterProfile profile) {
        if (!MemberEligibility.isEligibleProfile(profile)) {
            throw new IllegalArgumentException("El miembro requiere un nombre, una casa y un rol válidos.");
        }
        var changes = new LinkedHashMap<>(data.changes());
        changes.put(profile.id(), profile);
        if (store != null) write(changes, data.deleted());
        data.changes().put(profile.id(), profile);
        return profile;
    }

    private void write(Map<UUID, CharacterProfile> changes, Set<UUID> deleted) {
        try {
            Files.createDirectories(store.getParent());
            Path temporary = Files.createTempFile(store.getParent(), "personajes-", ".json");
            try {
                var rows = mapper.createArrayNode();
                for (var profile : changes.values()) {
                    ObjectNode row = mapper.valueToTree(profile);
                    if (deleted.contains(profile.id())) row.put("baja_local", true);
                    rows.add(row);
                }
                mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), rows);
                try {
                    // Sustituye el archivo completo en un solo paso para evitar lecturas parciales.
                    Files.move(temporary, store, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(temporary, store, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private record Data(List<CharacterProfile> seed, Map<UUID, CharacterProfile> changes, Set<UUID> deleted) {}
}
