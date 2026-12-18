package es.legadoescamado.anuario.characters;

import static es.legadoescamado.anuario.config.Texts.tr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import es.legadoescamado.anuario.characters.CharacterProfile.RemoteVersion;
import es.legadoescamado.anuario.config.ApiConfiguration;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/** Convierte las respuestas de FastAPI en fichas y gestiona las versiones necesarias para actualizar cada recurso. */
public final class HttpCharacterRepository implements CharacterRepository, LocationRepository, MagicRepository, MediaRepository {
    private static final String PATH = "api/v1/personajes";
    private final ApiClient client;
    private final Supplier<String> baseUrl;
    private volatile URI magicContract;

    public HttpCharacterRepository(ApiClient client, Supplier<String> baseUrl) {
        this.client = client;
        this.baseUrl = baseUrl;
    }

    public HttpCharacterRepository withCurrentEndpoint() {
        String endpoint = baseUrl.get();
        return new HttpCharacterRepository(client, () -> endpoint);
    }

    @Override public boolean requiresCompleteDocument() { return true; }

    @Override
    public CompletableFuture<Boolean> supportsMagic() {
        var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
        if (base.equals(magicContract)) return CompletableFuture.completedFuture(true);
        return client.read(base.resolve("openapi.json"), true, body -> {
            if (!body.path("paths").isObject()) throw new IllegalArgumentException("OpenAPI no contiene rutas.");
            var path = body.path("paths").path("/api/v1/personajes/{identificador}/magia");
            return path.has("get") && path.has("put") && path.has("patch") && path.has("delete");
        }).thenApply(supported -> {
            boolean available = supported.orElse(false);
            if (available) magicContract = base;
            return available;
        });
    }

    @Override
    public CompletableFuture<Optional<CharacterProfile.Magia>> findMagic(UUID id) {
        return findMagic(magicUri(id));
    }

    private CompletableFuture<Optional<CharacterProfile.Magia>> findMagic(URI uri) {
        return client.read(uri, false, HttpCharacterRepository::decodeMagic)
                .exceptionallyCompose(failure -> {
                    if (ApiFailure.cause(failure) instanceof ApiFailure.ResponseException response
                            && response.failure().status() == 404
                            && "COMPLEMENTO_XML_NO_ENCONTRADO".equals(response.failure().code())) {
                        return CompletableFuture.completedFuture(Optional.empty());
                    }
                    return CompletableFuture.failedFuture(translateMagic(failure));
                });
    }

    @Override
    public CompletableFuture<CharacterProfile.Magia> createMagic(UUID id) {
        return CompletableFuture.failedFuture(new IllegalArgumentException(tr("requiredMagic")));
    }

    @Override
    public CompletableFuture<CharacterProfile.Magia> createMagic(UUID id, CharacterProfile.Magia draft) {
        var uri = magicUri(id);
        return findMagic(uri).thenCompose(current -> {
            if (current.isPresent()) return CompletableFuture.failedFuture(new MagicException(Failure.CONFLICT));
            return writeMagic(uri, "PUT", 201, null, draft);
        });
    }

    @Override
    public CompletableFuture<CharacterProfile.Magia> updateMagic(UUID id, CharacterProfile.Magia original,
                                                                  CharacterProfile.Magia edited) {
        return writeMagic(magicUri(id), "PATCH", 200, original, edited);
    }

    private CompletableFuture<CharacterProfile.Magia> writeMagic(URI uri, String method, int status,
            CharacterProfile.Magia original, CharacterProfile.Magia edited) {
        try {
            var body = JsonNodeFactory.instance.objectNode();
            if (original == null || !Objects.equals(original.patronus(), edited.patronus())) {
                body.put("patronus", validateMagicText(edited.patronus(), 100, "Patronus"));
            }
            if (original == null || !Objects.equals(original.historia(), edited.historia())) {
                body.put("historia", validateMagicText(edited.historia(), 10_000, "Historia"));
            }
            if (original == null || !original.varitas().equals(edited.varitas())) {
                var wands = body.putArray("varitas");
                edited.varitas().forEach(wand -> wands.add(validateMagicText(wand, 300, "Varita")));
            }
            if (body.isEmpty()) throw new IllegalArgumentException("No hay cambios que guardar.");
            return client.writeJson(uri, method, status, body, original == null ? null : magicTag(original),
                    HttpCharacterRepository::decodeMagic)
                    .exceptionallyCompose(failure -> CompletableFuture.failedFuture(translateMagic(failure)));
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    @Override
    public CompletableFuture<Void> deleteMagic(UUID id, CharacterProfile.Magia original) {
        var uri = magicUri(id);
        return findMagic(uri).thenCompose(current -> {
            if (current.isEmpty()) return CompletableFuture.<Void>completedFuture(null);
            if (!current.orElseThrow().equals(original)) {
                return CompletableFuture.failedFuture(new MagicException(Failure.CONFLICT));
            }
            return client.delete(uri);
        }).exceptionallyCompose(failure -> CompletableFuture.failedFuture(translateMagic(failure)));
    }

    private URI magicUri(UUID id) {
        return memberUri(ApiConfiguration.parse(baseUrl.get()).baseUrl(), id).resolve(id + "/magia");
    }

    private static String validateMagicText(String value, int limit, String field) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > limit) {
            throw new IllegalArgumentException(field + ": introduce entre 1 y " + limit + " caracteres.");
        }
        return text;
    }

    private static String magicTag(CharacterProfile.Magia magic) {
        if (magic.revision() == null || magic.revision().signum() <= 0) {
            throw new IllegalArgumentException("Recarga la ficha para obtener la revisión XML.");
        }
        return "\"" + magic.revision() + "\"";
    }

    private static CharacterProfile.Magia decodeMagic(JsonNode body, java.net.http.HttpHeaders headers) {
        var revision = body.path("revision");
        if (!revision.isIntegralNumber()) throw new IllegalArgumentException("Falta la revisión XML.");
        if (!body.path("varitas").isArray()) throw new IllegalArgumentException("Falta la lista de varitas.");
        var wands = strings(body.path("varitas"));
        wands.forEach(wand -> validateMagicText(wand, 300, "Varita"));
        var document = new CharacterProfile.Magia(validateMagicText(requiredText(body, "patronus"), 100, "Patronus"),
                wands, validateMagicText(requiredText(body, "historia"), 10_000, "Historia"), revision.bigIntegerValue());
        if (!magicTag(document).equals(headers.firstValue("ETag").orElse(null))) {
            throw new IllegalArgumentException("El ETag no coincide con la revisión XML.");
        }
        return document;
    }

    private static Throwable translateMagic(Throwable failure) {
        var cause = ApiFailure.cause(failure);
        if (cause instanceof ApiFailure.ResponseException response) {
            var api = response.failure();
            if (api.status() == 409 || (api.status() == 404 && "COMPLEMENTO_XML_NO_ENCONTRADO".equals(api.code()))) {
                return new MagicException(Failure.CONFLICT);
            }
            if (api.status() == 404 && "PERSONAJE_NO_ENCONTRADO".equals(api.code())) {
                return new MagicException(Failure.STUDENT_MISSING);
            }
        }
        return cause;
    }

    @Override public boolean remote() { return true; }

    private static URI mediaUri(URI base, UUID member, String suffix) {
        return memberUri(base, member).resolve(member + "/multimedia" + suffix);
    }

    @Override
    public CompletableFuture<List<MediaRepository.Item>> findMedia(UUID id) {
        var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
        return mapRead(client.read(mediaUri(base, id, ""), false, body -> {
            var data = body.has("multimedia") ? body.path("multimedia") : body;
            if (body.has("id") && !id.toString().equals(requiredText(body, "id"))) {
                throw new IllegalArgumentException("La galería no pertenece al miembro consultado.");
            }
            return mediaItems(id, base, data);
        }), Optional::orElseThrow);
    }

    @Override
    public CompletableFuture<CharacterProfile> importMedia(UUID id, MediaRepository.Kind kind,
            List<java.nio.file.Path> files, Long durationMillis) {
        var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
        var source = new HttpCharacterRepository(client, base::toString);
        if (files.isEmpty() || (kind != MediaRepository.Kind.IMAGE && files.size() != 1)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Selecciona un archivo válido."));
        }
        String path = switch (kind) {
            case PROFILE -> "/perfil";
            case IMAGE -> "/imagenes";
            case VIDEO -> "/videos";
        };
        var selected = List.copyOf(files);
        return CompletableFuture.supplyAsync(() -> selected.stream().map(file -> {
            try {
                long size = java.nio.file.Files.size(file);
                long limit = MediaRepository.maximumBytes(kind);
                if (!java.nio.file.Files.isRegularFile(file) || size <= 0 || size > limit) {
                    throw new java.io.IOException("Selecciona un archivo de hasta " + (limit / 1024 / 1024) + " MiB.");
                }
                if (kind != MediaRepository.Kind.VIDEO) return LocalMediaFiles.imageMime(file);
                String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                if (name.endsWith(".mp4")) {
                    LocalMediaFiles.videoDuration(file);
                    return "video/mp4";
                }
                if (name.endsWith(".webm")) return "video/webm";
                throw new java.io.IOException("Selecciona un vídeo MP4 o WebM.");
            } catch (java.io.IOException error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }).toList()).thenCompose(types -> source.loadDetail(id).thenCompose(found -> {
            if (found.isEmpty()) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("El miembro ya no está disponible en la comunidad educativa."));
            }
            CompletableFuture<Void> writes = CompletableFuture.completedFuture(null);
            for (int i = 0; i < selected.size(); i++) {
                var file = selected.get(i);
                String type = types.get(i);
                writes = writes.thenCompose(ignored -> {
                    try {
                        return client.upload(mediaUri(base, id, path), file, type);
                    } catch (java.io.IOException error) {
                        return CompletableFuture.failedFuture(error);
                    }
                });
            }
            return writes.thenCompose(ignored -> source.loadDetail(id)).thenApply(Optional::orElseThrow);
        }));
    }

    @Override
    public CompletableFuture<CharacterProfile> deleteMedia(MediaRepository.Item expected) {
        if (!canDelete(expected)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("El archivo no tiene un identificador multimedia válido."));
        }
        var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
        var source = new HttpCharacterRepository(client, base::toString);
        // La revisión pertenece al medio confirmado, no a la ficha ni al listado.
        String tag = expected.revision() == null ? null : "\"" + expected.revision() + "\"";
        return client.delete(base.resolve("api/v1/multimedia/" + expected.id()), tag)
                .thenCompose(ignored -> source.loadDetail(expected.memberId())).thenApply(Optional::orElseThrow);
    }

    @Override
    public CompletableFuture<URI> content(MediaRepository.Item item) {
        var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
        return CompletableFuture.completedFuture(mediaContent(base, item.id()));
    }

    @Override
    public CompletableFuture<Void> download(MediaRepository.Item item, java.nio.file.Path destination, boolean replace) {
        var uri = content(item);
        if (uri.isCompletedExceptionally()) return uri.thenApply(ignored -> null);
        return client.download(uri.join(), destination,
                MediaRepository.maximumBytes(item.kind()), replace, item.mime(), item.bytes());
    }

    public static Integer reportVersion(CharacterProfile profile) {
        return profile.remoteVersion() == null ? null : profile.remoteVersion().version();
    }

    /** El informe solo admite la referencia de perfil de FastAPI del mismo origen. */
    public static URI reportPhoto(CharacterProfile profile) {
        var remote = profile.remoteVersion();
        if (remote == null || remote.photoReference() == null || remote.photoReference().isBlank()) return null;
        String resolved = remotePhoto(remote.base(), remote.photoReference());
        if (resolved == null) throw new IllegalArgumentException("Referencia de foto inválida.");
        URI photo = URI.create(resolved);
        URI base = remote.base();
        if (!base.getScheme().equalsIgnoreCase(photo.getScheme())
                || !base.getHost().equalsIgnoreCase(photo.getHost()) || port(base) != port(photo)) {
            throw new IllegalArgumentException("La foto de perfil no está servida por FastAPI.");
        }
        return photo;
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    @Override
    public CompletableFuture<Page> search(Query query) {
        if (query.speciesMatch() == SpeciesMatch.UNSPECIFIED) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException("FastAPI no ofrece un filtro por especie ausente."));
        }
        try {
            URI base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
            int page = Math.addExact(query.page(), 1);
            if (query.size() > 100) throw new IllegalArgumentException("La API admite hasta 100 miembros por página.");
            var params = new StringBuilder("?size=").append(query.size());
            if (!query.text().isEmpty()) append(params, "nombre", query.text());
            if (query.house() != null) append(params, "casa", query.house().label());
            if (query.role() != null) append(params, "rol", query.role().toString());
            if (query.species() != null) append(params, "especie", query.species());
            return mapRead(client.read(base.resolve(PATH + params + "&page=" + page), false,
                    row -> readPage(row, base, page, query.size())), Optional::orElseThrow);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    /** Filtra los miembros antes de paginar para evitar huecos en la tabla. */
    @Override
    public CompletableFuture<Page> searchMembers(Query query) {
        if (query.size() > 100) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("La API admite hasta 100 miembros por página."));
        }
        var source = withCurrentEndpoint();
        var result = new CompletableFuture<Page>();
        source.collectMemberPages(query, 0, -1, new ArrayList<>(), new HashSet<>(), result);
        return result;
    }

    // Acumula las fichas admitidas y registra los identificadores ya vistos entre páginas.
    private void collectMemberPages(Query query, int index, int total,
                                    List<CharacterProfile> members, HashSet<UUID> seen,
                                    CompletableFuture<Page> result) {
        if (result.isDone()) return;
        int batchSize = 100;
        var batch = new Query(query.text(), query.house(), query.role(), index, batchSize,
                query.sort(), query.species(), query.speciesMatch());
        var pending = search(batch);
        result.whenComplete((value, failure) -> {
            if (result.isCancelled()) pending.cancel(true);
        });
        pending.whenComplete((page, failure) -> {
            if (result.isDone()) return;
            if (failure != null) {
                result.completeExceptionally(failure);
                return;
            }
            int expected = total < 0 ? page.total() : total;
            if (page.total() != expected
                    || page.sourceRows().size() != Math.min(batchSize, expected - seen.size())) {
                result.completeExceptionally(new IllegalStateException("El listado cambió o llegó incompleto. Vuelve a intentarlo."));
                return;
            }
            for (var row : page.sourceRows()) {
                if (!seen.add(row.id())) {
                    result.completeExceptionally(new IllegalStateException("El listado contiene personajes duplicados. Vuelve a intentarlo."));
                    return;
                }
            }
            members.addAll(page.items());
            if (seen.size() < expected) {
                collectMemberPages(query, index + 1, expected, members, seen, result);
                return;
            }
            if (!query.sort().isEmpty()) members.sort(CharacterRepository.order(query.sort()));
            int start = (int) Math.min((long) query.page() * query.size(), members.size());
            int end = start + Math.min(query.size(), members.size() - start);
            result.complete(new Page(members.subList(start, end), members.size()));
        });
    }

    private static Page readPage(JsonNode response, URI base, int page, int size) {
        var rows = response.path("items");
        int total = pageNumber(response, "total");
        int pages = pageNumber(response, "total_pages");
        if (!rows.isArray() || pageNumber(response, "page") != page || pageNumber(response, "size") != size
                || pages != (total == 0 ? 0 : 1 + (total - 1) / size)
                || rows.size() > size) {
            throw new IllegalArgumentException("Página inválida");
        }
        var items = new ArrayList<CharacterProfile>();
        var sourceRows = new ArrayList<SourceRow>();
        for (var row : rows) {
            var profile = profile(row, base);
            sourceRows.add(new SourceRow(profile.id(), reportVersion(profile)));
            if (MemberEligibility.isEligibleProfile(profile)) items.add(profile);
        }
        return new Page(items, total, sourceRows);
    }

    private static int pageNumber(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw new IllegalArgumentException("Paginación inválida");
        }
        return value.intValue();
    }

    @Override
    public CompletableFuture<Optional<CharacterProfile>> findById(UUID id) {
        return findById(id, true);
    }

    @Override
    public CompletableFuture<Optional<CharacterProfile>> loadDetail(UUID id) {
        return findById(id, false);
    }

    private CompletableFuture<Optional<CharacterProfile>> findById(UUID id, boolean allowNotFound) {
        try {
            var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
            return mapRead(client.read(memberUri(base, id), allowNotFound,
                    (row, headers) -> profile(row, base, headers.firstValue("ETag").orElse(null), id)),
                    result -> result.filter(MemberEligibility::isEligibleProfile));
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    private static <T, R> CompletableFuture<R> mapRead(CompletableFuture<T> request, Function<T, R> map) {
        var result = request.thenApply(map);
        result.whenComplete((value, failure) -> {
            if (result.isCancelled()) request.cancel(true);
        });
        return result;
    }

    @Override
    public CompletableFuture<CharacterProfile> save(CharacterProfile profile) {
        return writeMember(null, profile);
    }

    @Override
    public CompletableFuture<CharacterProfile> update(CharacterProfile original, CharacterProfile edited) {
        return writeMember(Objects.requireNonNull(original), edited);
    }

    private CompletableFuture<CharacterProfile> writeMember(CharacterProfile original, CharacterProfile edited) {
        try {
            requireEligible(edited);
            var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
            String name = MemberEligibility.checkedName(edited.nombre());
            var body = JsonNodeFactory.instance.objectNode();
            if (original == null || !original.nombre().equals(name)) body.put("nombre", name);
            if (original == null || original.casa() != edited.casa()) body.put("casa", edited.house().label());
            if (original == null || !Objects.equals(original.rol(), edited.rol())) body.put("rol", edited.rol());
            String species = edited.especie();
            if (original == null ? species != null : !Objects.equals(original.especie(), species)) {
                body.put("especie", species);
            }
            var birth = edited.nacimientoConfirmado();
            if (original == null ? birth != null : !Objects.equals(original.nacimientoConfirmado(), birth)) {
                if (birth == null) body.putNull("nacimiento");
                else {
                    body.put("nacimiento", birth.toString());
                    // FastAPI rechaza la fecha confirmada si también se envía la sugerencia importada.
                    if (original != null && original.nacimiento() != null) body.putNull("nacimiento_provisional");
                }
            }
            var nationalities = edited.nacionalidadesConfirmadas();
            if (original == null ? !nationalities.isEmpty() : !original.nacionalidadesConfirmadas().equals(nationalities)) {
                var values = body.putArray("nacionalidad");
                for (String value : nationalities) {
                    boolean alreadyConfirmed = original != null && original.nacionalidadesConfirmadas().contains(value);
                    values.add(alreadyConfirmed ? value : NationalityCatalog.apiValue(value));
                }
            }
            String description = edited.descripcion();
            if (original == null ? description != null : !Objects.equals(original.descripcion(), description)) {
                if (description == null) body.putNull("descripcion");
                else body.put("descripcion", description);
            }
            String gender = edited.genero();
            if (original == null ? gender != null : !Objects.equals(original.genero(), gender)) {
                if (gender == null) body.putNull("genero");
                else body.put("genero", gender);
            }
            var aliases = edited.alias();
            if (original == null ? !aliases.isEmpty() : !original.alias().equals(aliases)) {
                var values = body.putArray("alias");
                aliases.forEach(values::add);
            }
            if (original == null) return client.writeJson(base.resolve(PATH), "POST", 201, body, null,
                    (row, headers) -> profile(row, base, headers.firstValue("ETag").orElse(null), null));
            if (!original.id().equals(edited.id())) throw new IllegalArgumentException("UUID de edición inesperado.");
            if (body.isEmpty()) return CompletableFuture.completedFuture(original);
            String etag = versionFor(original, base);
            return client.writeJson(memberUri(base, original.id()), "PATCH", 200, body, etag,
                    (row, headers) -> profile(row, base, headers.firstValue("ETag").orElse(null), original.id()));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public CompletableFuture<Void> delete(CharacterProfile original) {
        try {
            requireEligible(original);
            var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
            requireSource(original, base);
            // La API actual no admite If-Match al eliminar la ficha.
            return client.delete(memberUri(base, original.id()));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public CompletableFuture<Optional<CharacterProfile>> findLocationProfile(CharacterProfile member) {
        try {
            requireSource(member, ApiConfiguration.parse(baseUrl.get()).baseUrl());
            return findById(member.id());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public CompletableFuture<Optional<Ubicacion>> findLocation(UUID id) {
        return findById(id).thenApply(result -> result.map(CharacterProfile::ubicacionMuggle));
    }

    @Override
    public CompletableFuture<Ubicacion> saveLocation(UUID id, Ubicacion expected, Ubicacion value) {
        return findById(id).thenCompose(member -> changeLocation(member.orElseThrow(() -> httpError(404)), expected, value))
                .thenApply(CharacterProfile::ubicacionMuggle);
    }

    @Override
    public CompletableFuture<Void> deleteLocation(UUID id, Ubicacion expected) {
        return saveLocation(id, expected, null).thenApply(ignored -> null);
    }

    @Override
    public CompletableFuture<CharacterProfile> changeLocation(CharacterProfile member, Ubicacion expected, Ubicacion value) {
        try {
            if (!Objects.equals(member.ubicacionMuggle(), expected)) throw httpError(409);
            var base = ApiConfiguration.parse(baseUrl.get()).baseUrl();
            String etag = versionFor(member, base);
            var nodes = JsonNodeFactory.instance;
            JsonNode body = value == null ? nodes.nullNode() : nodes.objectNode()
                    .put("latitud", value.latitud()).put("longitud", value.longitud()).put("nombre_lugar", value.nombre());
            return client.writeJson(base.resolve(PATH + "/" + member.id() + "/ubicacion"), "PUT", 200, body, etag,
                    (row, headers) -> profile(row, base, headers.firstValue("ETag").orElse(null), member.id()));
        } catch (IllegalArgumentException | IllegalStateException | ApiFailure.ResponseException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static ApiFailure.ResponseException httpError(int status) {
        return new ApiFailure.ResponseException(new ApiFailure(status, "", "", ""));
    }

    private static URI memberUri(URI base, UUID id) { return base.resolve(PATH + "/" + id); }

    private static void requireEligible(CharacterProfile profile) {
        if (!MemberEligibility.isEligibleProfile(profile)) throw new IllegalArgumentException("El perfil no pertenece a la comunidad educativa.");
    }

    private static void requireSource(CharacterProfile profile, URI base) {
        if (profile.remoteVersion() == null || !base.equals(profile.remoteVersion().base())) {
            throw new IllegalStateException("La ficha no corresponde a la API configurada. Vuelve a consultarla.");
        }
    }

    // Antes de enviar If-Match, comprueba que la versión pertenece al servidor activo.
    private static String versionFor(CharacterProfile profile, URI base) {
        requireEligible(profile);
        requireSource(profile, base);
        String etag = profile.remoteVersion().etag();
        if (etag == null || !etag.matches("\"[1-9][0-9]*\"")) {
            throw new IllegalStateException("FastAPI no devolvió un ETag válido. Vuelve a consultar la ficha.");
        }
        return etag;
    }

    private static CharacterProfile profile(JsonNode row, URI base) {
        return profile(row, base, null, null);
    }

    private static CharacterProfile profile(JsonNode row, URI base, String etag, UUID expectedId) {
        if (row == null || !row.isObject()) throw new IllegalArgumentException("Ficha inválida");
        UUID id = UUID.fromString(requiredText(row, "id"));
        if (expectedId != null && !expectedId.equals(id)) throw new IllegalArgumentException("UUID de ficha inesperado");
        String houseName = optionalText(row, "casa");
        var house = MemberEligibility.houses().stream().filter(h -> h.label().equals(houseName))
                .findFirst().orElse(null);
        String roleName = optionalText(row, "rol");
        var role = MemberEligibility.Role.fromLabel(roleName);
        String birth = optionalText(row, "nacimiento");
        var magic = optionalObject(row, "magia");
        var revision = magic.path("revision");
        if (!revision.isMissingNode() && (!revision.isIntegralNumber() || revision.bigIntegerValue().signum() <= 0)) {
            throw new IllegalArgumentException("La revisión del complemento XML debe ser un entero positivo");
        }
        var magicRead = magic.isMissingNode() ? CharacterProfile.MagicRead.OMITTED
                : magic.isNull() ? CharacterProfile.MagicRead.ABSENT
                : !magic.has("patronus") || !magic.has("historia") || revision.isMissingNode()
                        ? CharacterProfile.MagicRead.PARTIAL : CharacterProfile.MagicRead.COMPLETE;
        var location = optionalObject(row, "ubicacion_muggle");
        var media = optionalObject(row, "multimedia");
        String photo = optionalText(row, "imagen_url");
        for (var image : media.path("imagenes")) {
            if ("perfil".equals(image.path("tipo").asText())) {
                photo = mediaReference(base, image, UUID.fromString(requiredText(image, "id")));
                break;
            }
        }
        var version = row.path("version");
        if (etag == null && version.isIntegralNumber() && version.canConvertToLong() && version.longValue() > 0) {
            etag = "\"" + version.longValue() + "\"";
        }
        return new CharacterProfile(id, requiredText(row, "nombre"),
                house, role == null ? roleName : role.toString(), optionalText(row, "descripcion"),
                optionalText(row, "nacimiento_provisional"), optionalText(row, "nacionalidad_provisional"),
                optionalText(row, "especie"), optionalText(row, "genero"),
                magic.isObject() ? new CharacterProfile.Magia(magicText(magic, "patronus"),
                        strings(magic.path("varitas")), magicText(magic, "historia")) : null,
                remotePhoto(base, photo),
                location.isObject() ? new CharacterProfile.Ubicacion(new BigDecimal(location.path("latitud").asText()),
                        new BigDecimal(location.path("longitud").asText()), requiredText(location, "nombre_lugar"),
                        optionalText(location, "actualizada_en"), optionalText(location, "origen")) : null,
                media.isObject() ? media : null, strings(row.path("alias")),
                birth == null ? null : LocalDate.parse(birth), strings(row.path("nacionalidad")),
                new RemoteVersion(base, etag, photo,
                        row.path("version").isIntegralNumber() && row.path("version").canConvertToInt()
                                ? row.path("version").intValue() : null,
                        magicRead, revision.isMissingNode() ? null : revision.bigIntegerValue()));
    }

    private static String magicText(JsonNode magic, String key) {
        var field = magic.path(key);
        if (field.isMissingNode()) return null;
        if (!field.isTextual()) throw new IllegalArgumentException("Se esperaba texto en magia." + key);
        return field.textValue();
    }

    private static JsonNode optionalObject(JsonNode row, String key) {
        var field = row.path(key);
        if (!field.isMissingNode() && !field.isNull() && !field.isObject()) {
            throw new IllegalArgumentException("Se esperaba un objeto");
        }
        return field;
    }

    public static URI mediaContent(URI base, UUID fileId) {
        return base.resolve("api/v1/multimedia/" + fileId + "/contenido");
    }

    public static List<MediaRepository.Item> galleryItems(CharacterProfile profile, MediaRepository.Kind kind) {
        return mediaItems(profile.id(), profile.remoteVersion().base(), profile.multimedia(), kind != MediaRepository.Kind.VIDEO,
                kind != MediaRepository.Kind.PROFILE).stream()
                .filter(item -> item.kind() == kind).toList();
    }

    private static List<MediaRepository.Item> mediaItems(UUID memberId, URI base, JsonNode metadata) {
        var result = new ArrayList<MediaRepository.Item>();
        result.addAll(mediaItems(memberId, base, metadata, true, false));
        result.addAll(mediaItems(memberId, base, metadata, false, false));
        return List.copyOf(result);
    }

    private static List<MediaRepository.Item> mediaItems(UUID memberId, URI base, JsonNode metadata,
                                                         boolean images, boolean omitProfile) {
        if (metadata == null || !metadata.path(images ? "imagenes" : "videos").isArray()) {
            throw new IllegalArgumentException("La ficha no incluye la colección multimedia.");
        }
        var result = new ArrayList<MediaRepository.Item>();
        for (var entry : metadata.path(images ? "imagenes" : "videos")) {
            MediaRepository.Kind kind = MediaRepository.Kind.VIDEO;
            if (images) {
                var type = requiredText(entry, "tipo");
                kind = switch (type) {
                    case "perfil" -> MediaRepository.Kind.PROFILE;
                    case "galeria" -> MediaRepository.Kind.IMAGE;
                    default -> throw new IllegalArgumentException("Tipo de imagen desconocido.");
                };
                if (omitProfile && kind == MediaRepository.Kind.PROFILE) continue;
            }
            UUID id = UUID.fromString(requiredText(entry, "id"));
            String mime = requiredText(entry, "mime");
            var size = entry.path("bytes");
            if (!size.isIntegralNumber() || !size.canConvertToLong() || size.longValue() < 0)
                throw new IllegalArgumentException("Tamaño multimedia no disponible.");
            var revision = entry.get("revision");
            if (revision != null && (!revision.isIntegralNumber() || !revision.canConvertToLong()
                    || revision.longValue() < 1)) {
                throw new IllegalArgumentException("La revisión del archivo multimedia no es válida.");
            }
            var duration = entry.path("duracion_segundos");
            result.add(new MediaRepository.Item(id, memberId, kind,
                    (kind == MediaRepository.Kind.PROFILE ? "Foto de perfil" : (images ? "Imagen " : "Vídeo ")
                            + (result.size() + 1)),
                    mediaReference(base, entry, id), mime,
                    size.longValue(), requiredText(entry, "fecha"),
                    duration.isNumber() ? Math.round(duration.asDouble() * 1000) : null,
                    revision == null ? null : revision.longValue()));
        }
        return result;
    }

    private static String mediaReference(URI base, JsonNode entry, UUID id) {
        String published = optionalText(entry, "url");
        if (published == null) return mediaContent(base, id).toString();
        String resolved = remotePhoto(base, published);
        if (resolved == null) throw new IllegalArgumentException("URL multimedia inválida.");
        return resolved;
    }

    private static String optionalText(JsonNode row, String key) {
        var field = row.path(key);
        if (field.isMissingNode() || field.isNull()) return null;
        if (!field.isTextual()) throw new IllegalArgumentException("Se esperaba texto");
        return field.textValue();
    }

    private static String requiredText(JsonNode row, String key) {
        String value = optionalText(row, key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Falta un campo de texto");
        return value;
    }

    private static List<String> strings(JsonNode array) {
        var values = new ArrayList<String>();
        if (array.isMissingNode()) return values;
        if (!array.isArray()) throw new IllegalArgumentException("Se esperaba una lista");
        for (var value : array) {
            if (!value.isTextual()) throw new IllegalArgumentException("Se esperaba texto");
            values.add(value.textValue());
        }
        return values;
    }

    private static String remotePhoto(URI base, String reference) {
        if (reference == null || reference.isBlank()) return null;
        try {
            var uri = base.resolve(reference);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null ? uri.toString() : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static void append(StringBuilder params, String key, String value) {
        params.append('&').append(key).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8));
    }
}
