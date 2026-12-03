package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.characters.CharacterProfile.RemoteVersion;
import es.legadoescamado.anuario.config.ApiConfiguration;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class HttpCharacterRepository implements CharacterRepository {
    private static final String PATH = "api/v1/personajes";
    private final ApiClient client;
    private final Supplier<String> baseUrl;

    public HttpCharacterRepository(ApiClient client, Supplier<String> baseUrl) {
        this.client = client;
        this.baseUrl = baseUrl;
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
            if (!query.text().isEmpty()) append(params, "q", query.text());
            if (query.house() != null) append(params, "casa", query.house().label());
            if (query.role() != null) append(params, "rol", query.role().toString());
            if (query.species() != null) append(params, "especie", query.species());
            return client.read(base.resolve(PATH + params + "&page=" + page), false,
                    row -> readPage(row, base, page, query.size())).thenApply(Optional::orElseThrow);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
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
        for (var row : rows) {
            var profile = profile(row, base);
            if (MemberEligibility.isEligibleProfile(profile)) items.add(profile);
        }
        return new Page(items, total);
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
            return client.read(memberUri(base, id), allowNotFound,
                    (row, headers) -> profile(row, base, headers.firstValue("ETag").orElse(null), id))
                    .thenApply(result -> result.filter(MemberEligibility::isEligibleProfile));
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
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
                else body.put("nacimiento", birth.toString());
            }
            var nationalities = edited.nacionalidadesConfirmadas();
            if (original == null ? !nationalities.isEmpty() : !original.nacionalidadesConfirmadas().equals(nationalities)) {
                var values = body.putArray("nacionalidad");
                for (String value : nationalities) {
                    boolean alreadyConfirmed = original != null && original.nacionalidadesConfirmadas().contains(value);
                    values.add(alreadyConfirmed ? value : NationalityCatalog.apiValue(value));
                }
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
            // DELETE does not implement If-Match in the current API.
            return client.delete(memberUri(base, original.id()));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return CompletableFuture.failedFuture(failure);
        }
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
        var location = optionalObject(row, "ubicacion_muggle");
        var media = optionalObject(row, "multimedia");
        var version = row.path("version");
        if (etag == null && version.isIntegralNumber() && version.canConvertToLong() && version.longValue() > 0) {
            etag = "\"" + version.longValue() + "\"";
        }
        return new CharacterProfile(id, requiredText(row, "nombre"),
                house, role == null ? roleName : role.toString(), optionalText(row, "descripcion"),
                optionalText(row, "nacimiento_provisional"), optionalText(row, "nacionalidad_provisional"),
                optionalText(row, "especie"), optionalText(row, "genero"),
                magic.isObject() ? new CharacterProfile.Magia(optionalText(magic, "patronus"),
                        strings(magic.path("varitas")), optionalText(magic, "historia")) : null,
                remotePhoto(base, optionalText(row, "imagen_url")),
                location.isObject() ? new CharacterProfile.Ubicacion(new BigDecimal(location.path("latitud").asText()),
                        new BigDecimal(location.path("longitud").asText()), requiredText(location, "nombre_lugar")) : null,
                media.isObject() ? media : null, strings(row.path("alias")),
                birth == null ? null : LocalDate.parse(birth), strings(row.path("nacionalidad")),
                new RemoteVersion(base, etag));
    }

    private static JsonNode optionalObject(JsonNode row, String key) {
        var field = row.path(key);
        if (!field.isMissingNode() && !field.isNull() && !field.isObject()) {
            throw new IllegalArgumentException("Se esperaba un objeto");
        }
        return field;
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
