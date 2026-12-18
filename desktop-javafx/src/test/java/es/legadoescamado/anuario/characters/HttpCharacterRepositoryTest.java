package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.config.ApiConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class HttpCharacterRepositoryTest {
    private static final UUID ID = UUID.fromString("12345678-0000-4000-8000-000000000001");
    private static final String MEMBER = """
            {"id":"%s","nombre":"Éloïse","casa":"Ravenclaw","rol":"profesor"}
            """.formatted(ID).strip();
    private HttpServer server;
    private HttpCharacterRepository repository;
    private final AtomicReference<String> request = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> ifMatch = new AtomicReference<>();
    private final AtomicReference<String> contentType = new AtomicReference<>();
    private final AtomicReference<String> contentLength = new AtomicReference<>();
    private final AtomicReference<String> upgrade = new AtomicReference<>();
    private final AtomicReference<String> http2Settings = new AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
    private final AtomicReference<String> etag = new AtomicReference<>("\"1\"");
    private record Response(int code, String json) {}
    private java.util.function.Function<String, Response> response;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", exchange -> {
            try (exchange) {
                var uri = exchange.getRequestURI().toString();
                requests.incrementAndGet();
                request.set(exchange.getRequestMethod() + " " + uri);
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                ifMatch.set(exchange.getRequestHeaders().getFirst("If-Match"));
                contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                contentLength.set(exchange.getRequestHeaders().getFirst("Content-Length"));
                upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
                http2Settings.set(exchange.getRequestHeaders().getFirst("HTTP2-Settings"));
                var result = response.apply(uri);
                var body = result.json().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("X-Request-ID", "http-repository-test");
                if (etag.get() != null) exchange.getResponseHeaders().set("ETag", etag.get());
                exchange.sendResponseHeaders(result.code(), result.code() == 204 ? -1 : body.length);
                if (result.code() != 204) exchange.getResponseBody().write(body);
            }
        });
        server.start();
        repository = new HttpCharacterRepository(new ApiClient(),
                () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/");
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void magicUsesIndependentRevisionAndNeverSendsUnchangedFields() throws Exception {
        String path = "/api/v1/personajes/" + ID + "/magia";
        String missing = "{\"status\":404,\"error\":\"COMPLEMENTO_XML_NO_ENCONTRADO\",\"message\":\"Sin complemento\"}";
        response = uri -> {
            assertEquals(path, uri);
            return switch (request.get().split(" ")[0]) {
                case "GET" -> new Response(404, missing);
                case "PUT" -> new Response(201, """
                        {"patronus":"Ciervo","historia":"Historia","varitas":["Acebo"],"revision":1}
                        """);
                default -> new Response(500, "{}");
            };
        };
        assertTrue(repository.findMagic(ID).get(5, TimeUnit.SECONDS).isEmpty());
        var draft = new CharacterProfile.Magia("Ciervo", List.of("Acebo"), "Historia");
        var saved = repository.createMagic(ID, draft).get(5, TimeUnit.SECONDS);
        assertEquals(java.math.BigInteger.ONE, saved.revision());
        var mapper = new ObjectMapper();
        assertEquals(mapper.readTree("""
                {"patronus":"Ciervo","historia":"Historia","varitas":["Acebo"]}
                """), mapper.readTree(requestBody.get()));
        assertNull(ifMatch.get());

        response = uri -> new Response(200, """
                {"patronus":"Ciervo","historia":"Historia","varitas":[],"revision":2}
                """);
        etag.set("\"2\"");
        var edited = repository.updateMagic(ID, saved, new CharacterProfile.Magia("Ciervo", List.of(), "Historia"))
                .get(5, TimeUnit.SECONDS);
        assertEquals("PATCH " + path, request.get());
        assertEquals("\"1\"", ifMatch.get());
        assertEquals(mapper.readTree("{\"varitas\":[]}"), mapper.readTree(requestBody.get()));
        assertEquals(java.math.BigInteger.TWO, edited.revision());

        response = uri -> new Response(409, "{\"error\":{\"codigo\":\"CONFLICTO_REVISION\",\"mensaje\":\"Conflicto\"}}");
        var conflict = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.updateMagic(ID, saved, new CharacterProfile.Magia("Nutria", saved.varitas(), saved.historia()))
                        .get(5, TimeUnit.SECONDS));
        assertEquals(MagicRepository.Failure.CONFLICT,
                assertInstanceOf(MagicRepository.MagicException.class, conflict.getCause()).reason());
        response = uri -> request.get().startsWith("DELETE") ? new Response(204, "") : new Response(200, """
                {"patronus":"Ciervo","historia":"Historia","varitas":[],"revision":2}
                """);
        repository.deleteMagic(ID, edited).get(5, TimeUnit.SECONDS);
        assertEquals("DELETE " + path, request.get());
        assertNull(ifMatch.get());
    }

    @Test
    void deletingAlreadyMissingMagicDoesNotIssueAnotherDelete() throws Exception {
        response = uri -> new Response(404, """
                {"status":404,"error":"COMPLEMENTO_XML_NO_ENCONTRADO","message":"Sin complemento"}
                """);
        var original = new CharacterProfile.Magia("Ciervo", List.of(), "Historia", java.math.BigInteger.ONE);
        repository.deleteMagic(ID, original).get(5, TimeUnit.SECONDS);
        assertEquals(1, requests.get());
        assertTrue(request.get().startsWith("GET "));
    }

    @Test
    void rejectsIncompleteIndependentMagicInsteadOfSilentlyClearingWands() throws Exception {
        response = uri -> new Response(200, """
                {"patronus":"Ciervo","historia":"Historia","revision":1}
                """);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.findMagic(ID).get(5, TimeUnit.SECONDS));
        assertInstanceOf(ApiClient.ProtocolFailure.class, failure.getCause());
    }

    @Test
    void magicContractCanRecoverAfterTemporaryFailure() throws Exception {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/openapi.json", exchange -> {
            try (exchange) {
                boolean first = attempts.incrementAndGet() == 1;
                String body = first ? "{}" : """
                        {"paths":{"/api/v1/personajes/{identificador}/magia":{"get":{},"put":{},"patch":{},"delete":{}}}}
                        """;
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(first ? 503 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.supportsMagic().get(5, TimeUnit.SECONDS));
        assertTrue(repository.supportsMagic().get(5, TimeUnit.SECONDS));
        assertTrue(repository.supportsMagic().get(5, TimeUnit.SECONDS));
        assertEquals(2, attempts.get());
    }

    @Test
    void readsMultimediaUrlsAndLocationMetadataFromCurrentContract() throws Exception {
        var media = UUID.randomUUID();
        response = uri -> new Response(200, """
                {"imagenes":[],"videos":[{"id":"%s","mime":"video/mp4","bytes":100,
                "fecha":"2026-12-14T10:00:00Z","tipo":"video","duracion_segundos":2.5,
                "url":"https://media.example.org/actual"}]}
                """.formatted(media));
        var video = repository.findMedia(ID).get(5, TimeUnit.SECONDS).getFirst();
        assertEquals(MediaRepository.Kind.VIDEO, video.kind());
        assertEquals("https://media.example.org/actual", video.reference());
        assertEquals(2500L, video.durationMillis());
        response = uri -> new Response(200, MEMBER.substring(0, MEMBER.length() - 1) + """
                ,"ubicacion_muggle":{"latitud":40.4168,"longitud":-3.7038,"nombre_lugar":"Madrid",
                "actualizada_en":"2026-12-14T10:00:00Z","origen":"importacion"}}
                """);
        var place = repository.loadDetail(ID).get(5, TimeUnit.SECONDS).orElseThrow().ubicacionMuggle();
        assertEquals("2026-12-14T10:00:00Z", place.updatedAt());
        assertEquals("importacion", place.origen());
    }

    @Test
    void encodesExactSpeciesAndRejectsAnUnsupportedNullFilterBeforeSending() throws Exception {
        response = uri -> new Response(200, page(1, 10, 0, 0, ""));
        var values = java.util.Map.of(
                "Human (werewolf)", "Human+%28werewolf%29",
                "Half-human/half-giant", "Half-human%2Fhalf-giant",
                "Human (formerly), Ghost", "Human+%28formerly%29%2C+Ghost");
        for (var entry : values.entrySet()) {
            repository.search(new CharacterRepository.Query("Álias", CharacterProfile.House.GRYFFINDOR,
                    MemberEligibility.Role.STUDENT, 0, 10, List.of(), entry.getKey())).get(5, TimeUnit.SECONDS);
            assertEquals("GET /api/v1/personajes?size=10&nombre=%C3%81lias&casa=Gryffindor&rol=Estudiante&especie="
                    + entry.getValue() + "&page=1", request.get());
        }
        var unsupported = new CharacterRepository.Query("", null, null, 0, 10, List.of(), null,
                CharacterRepository.SpeciesMatch.UNSPECIFIED);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.search(unsupported).get(5, TimeUnit.SECONDS));
        assertInstanceOf(UnsupportedOperationException.class, failure.getCause());
        assertEquals(values.size(), requests.get());
    }

    @Test
    void createsMembersWithOptionalCatalogOrCustomSpecies() throws Exception {
        var mapper = new ObjectMapper();
        var stored = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        response = uri -> new Response(201, stored.toString());
        var draft = new CharacterProfile(UUID.randomUUID(), "Éloïse", CharacterProfile.House.RAVENCLAW,
                "Profesor", null, null, null, null, null, null, null, null, null, List.of(), null, List.of());
        for (String value : java.util.Arrays.asList("Human", null, "Linaje ártico (mixto)")) {
            stored.put("especie", value);
            var result = repository.save(withSpecies(draft, value)).get(5, TimeUnit.SECONDS);
            assertEquals(ID, result.id());
            assertEquals(value, result.especie());
            assertEquals("POST /api/v1/personajes", request.get());
            var expected = mapper.createObjectNode().put("nombre", "Éloïse").put("casa", "Ravenclaw")
                    .put("rol", "Profesor");
            if (value != null) expected.put("especie", value);
            assertEquals(expected, mapper.readTree(requestBody.get()));
        }
    }

    @Test
    void patchesSpeciesOnlyWhenChangedAndKeepsVersionAndExplicitNull() throws Exception {
        var mapper = new ObjectMapper();
        var stored = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        stored.put("especie", "Human (Werewolf)");
        response = uri -> new Response(200, stored.toString());
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var rename = original.withMemberDetails("Otro nombre", original.house(), original.rol(), null, List.of());
        var moved = original.withMemberDetails(original.nombre(), CharacterProfile.House.GRYFFINDOR,
                original.rol(), null, List.of());
        assertEquals("Human (Werewolf)", repository.update(original, rename).get(5, TimeUnit.SECONDS).especie());
        assertEquals(mapper.readTree("{\"nombre\":\"Otro nombre\"}"), mapper.readTree(requestBody.get()));
        repository.update(original, moved).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"casa\":\"Gryffindor\"}"), mapper.readTree(requestBody.get()));

        for (String value : java.util.Arrays.asList("Centaur", "Linaje ártico", null)) {
            stored.put("especie", value);
            etag.set("\"2\"");
            var saved = repository.update(original, withSpecies(original, value)).get(5, TimeUnit.SECONDS);
            assertEquals(value, saved.especie());
            assertEquals("PATCH /api/v1/personajes/" + ID, request.get());
            assertEquals("\"1\"", ifMatch.get());
            assertEquals(mapper.createObjectNode().put("especie", value), mapper.readTree(requestBody.get()));
        }
        for (int status : List.of(400, 409, 422)) {
            response = uri -> new Response(status, "{}");
            var rejected = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> repository.update(original, withSpecies(original, "Centaur")).get(5, TimeUnit.SECONDS));
            assertEquals(status, assertInstanceOf(ApiFailure.ResponseException.class, rejected.getCause()).failure().status());
            assertEquals("\"1\"", ifMatch.get());
        }
    }

    @Test
    void editsAndClearsGenderAndAliasesWithoutChangingOtherFields() throws Exception {
        var mapper = new ObjectMapper();
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.put("genero", "Female").put("descripcion", "Conservar")
                .put("imagen_url", "https://example.org/photo.png").putArray("alias").add("The Alias");
        response = uri -> new Response(200, row.toString());
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var edited = original.withPersonalDetails("Male", List.of("Al", "The Other Alias"));
        row.put("genero", "Male").putArray("alias").add("Al").add("The Other Alias");
        var saved = repository.update(original, edited).get(5, TimeUnit.SECONDS);
        assertEquals("PATCH /api/v1/personajes/" + ID, request.get());
        assertEquals("\"1\"", ifMatch.get());
        assertEquals(mapper.readTree("{\"genero\":\"Male\",\"alias\":[\"Al\",\"The Other Alias\"]}"), mapper.readTree(requestBody.get()));
        assertEquals("Male", saved.genero());
        assertEquals(List.of("Al", "The Other Alias"), saved.alias());
        assertEquals("Conservar", saved.descripcion());
        assertEquals(original.fotografia(), saved.fotografia());
        row.putNull("genero").putArray("alias");
        repository.update(saved, saved.withPersonalDetails(null, List.of())).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"genero\":null,\"alias\":[]}"), mapper.readTree(requestBody.get()));
        assertThrows(IllegalArgumentException.class, () -> original.withPersonalDetails("x".repeat(41), original.alias()));
        assertThrows(IllegalArgumentException.class, () -> original.withPersonalDetails("Male", List.of("Ál", "al")));
        assertThrows(IllegalArgumentException.class, () -> original.withPersonalDetails("Male", List.of("x".repeat(161))));
    }

    @Test
    void createsWithPersonalFieldsAndOmitsUnchangedFieldsInPatch() throws Exception {
        var mapper = new ObjectMapper();
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.put("genero", "Female").putArray("alias").add("Alias de prueba");
        response = uri -> new Response(201, row.toString());
        var draft = new CharacterProfile(UUID.randomUUID(), "Éloïse", CharacterProfile.House.RAVENCLAW,
                "Profesor", null, null, null, null, null, null, null, null, null, List.of(), null, List.of())
                .withPersonalDetails("Female", List.of("Alias de prueba"));
        var original = repository.save(draft).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"nombre\":\"Éloïse\",\"casa\":\"Ravenclaw\",\"rol\":\"Profesor\",\"genero\":\"Female\",\"alias\":[\"Alias de prueba\"]}"), mapper.readTree(requestBody.get()));
        response = uri -> new Response(200, row.toString());
        repository.update(original, original.withMemberDetails("Otro nombre", original.casa(), original.rol(),
                original.nacimientoConfirmado(), original.nacionalidadesConfirmadas())).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"nombre\":\"Otro nombre\"}"), mapper.readTree(requestBody.get()));
    }

    @Test
    void editsAndClearsDescriptionWithoutChangingAliasesOrPhoto() throws Exception {
        var mapper = new ObjectMapper();
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.put("descripcion", "Original").put("genero", "Female")
                .put("imagen_url", "https://example.org/photo.png").putArray("alias").add("Conservar");
        response = uri -> new Response(200, row.toString());
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var edited = original.withDescription("  Nueva descripción  ");
        row.put("descripcion", "Nueva descripción");
        var saved = repository.update(original, edited).get(5, TimeUnit.SECONDS);
        assertEquals("PATCH /api/v1/personajes/" + ID, request.get());
        assertEquals("\"1\"", ifMatch.get());
        assertEquals(mapper.readTree("{\"descripcion\":\"Nueva descripción\"}"), mapper.readTree(requestBody.get()));
        assertEquals("Nueva descripción", saved.descripcion());
        assertEquals(original.alias(), saved.alias());
        assertEquals(original.genero(), saved.genero());
        assertEquals(original.fotografia(), saved.fotografia());
        row.putNull("descripcion");
        repository.update(saved, saved.withDescription("  ")).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"descripcion\":null}"), mapper.readTree(requestBody.get()));
    }

    @Test
    void createsWithDescriptionAndGender() throws Exception {
        var mapper = new ObjectMapper();
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.put("descripcion", "Descripción nueva").put("genero", "Male");
        response = uri -> new Response(201, row.toString());
        var draft = new CharacterProfile(UUID.randomUUID(), "Éloïse", CharacterProfile.House.RAVENCLAW,
                "Profesor", null, null, null, null, null, null, null, null, null, List.of(), null, List.of())
                .withPersonalDetails("Male", List.of()).withDescription("Descripción nueva");
        repository.save(draft).get(5, TimeUnit.SECONDS);
        assertEquals(mapper.readTree("{\"nombre\":\"Éloïse\",\"casa\":\"Ravenclaw\",\"rol\":\"Profesor\",\"genero\":\"Male\",\"descripcion\":\"Descripción nueva\"}"), mapper.readTree(requestBody.get()));
    }

    private static CharacterProfile withSpecies(CharacterProfile profile, String value) {
        return profile.withMemberDetails(profile.nombre(), profile.house(), profile.rol(),
                profile.nacimientoConfirmado(), profile.nacionalidadesConfirmadas(), value);
    }

    @Test
    void combinesBackendFiltersAndRequestsOnlyTheSelectedPage() throws Exception {
        response = uri -> new Response(200, page(2, 1, 2, 2, MEMBER));
        var query = new CharacterRepository.Query("É & alias", CharacterProfile.House.RAVENCLAW,
                MemberEligibility.Role.TEACHER, 1, 1, List.of(), "Humana");
        var result = repository.search(query).get(5, TimeUnit.SECONDS);
        assertEquals(2, result.total());
        assertEquals(ID, result.items().getFirst().id());
        assertEquals(1, requests.get());
        assertEquals("GET /api/v1/personajes?size=1&nombre=%C3%89+%26+alias&casa=Ravenclaw&rol=Profesor&especie=Humana&page=2",
                request.get());
    }

    @Test
    void excludesIneligibleProfilesWithoutRewritingServerTotals() throws Exception {
        response = uri -> new Response(200, page(1, 1, 3, 3, MEMBER.replace("\"Ravenclaw\"", "null")));
        var result = repository.search(new CharacterRepository.Query("", null, 0, 1, List.of())).get(5, TimeUnit.SECONDS);
        assertTrue(result.items().isEmpty());
        assertEquals(3, result.total());
        assertEquals(1, requests.get());
        response = uri -> new Response(200, MEMBER.replace("\"Ravenclaw\"", "null"));
        assertTrue(repository.findById(ID).get(5, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void pagesEligibleMembersAcrossRawApiPages() throws Exception {
        var mapper = new ObjectMapper();
        var rows = new java.util.ArrayList<String>();
        for (int i = 0; i < 103; i++) {
            var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
            row.put("id", new UUID(0, i + 1).toString());
            row.put("nombre", "Miembro " + i);
            if (i < 100) row.putNull("casa");
            rows.add(row.toString());
        }
        response = uri -> {
            int index = uri.endsWith("page=1") ? 1 : 2;
            var batch = rows.subList((index - 1) * 100, Math.min(index * 100, rows.size()));
            return new Response(200, page(index, 100, 103, 2, String.join(",", batch)));
        };
        var first = repository.searchMembers(new CharacterRepository.Query("", null, 0, 2, List.of()))
                .get(5, TimeUnit.SECONDS);
        assertEquals(3, first.total());
        assertEquals(List.of("Miembro 100", "Miembro 101"),
                first.items().stream().map(CharacterProfile::nombre).toList());
        var second = repository.searchMembers(new CharacterRepository.Query("", null, 1, 2, List.of()))
                .get(5, TimeUnit.SECONDS);
        assertEquals(3, second.total());
        assertEquals(List.of("Miembro 102"), second.items().stream().map(CharacterProfile::nombre).toList());
        assertEquals(4, requests.get());
        var descending = List.of(new CharacterRepository.Sort(CharacterRepository.Field.NAME, false));
        var sorted = repository.searchMembers(new CharacterRepository.Query("", null, null, 0, 2, descending)).get();
        assertEquals(List.of("Miembro 102", "Miembro 101"), sorted.items().stream().map(CharacterProfile::nombre).toList());
    }

    @Test
    void opensGalleryContentFromTheConfiguredApiAndPrefersItsCurrentPortrait() throws Exception {
        UUID photo = UUID.randomUUID();
        UUID gallery = UUID.randomUUID();
        response = uri -> new Response(200, MEMBER.substring(0, MEMBER.length() - 1) + """
                ,"imagen_url":"https://example.org/original.jpg","multimedia":{"imagenes":[
                {"tipo":"perfil","id":"%s","mime":"image/png"},
                {"tipo":"galeria","id":"%s","mime":"image/jpeg","bytes":123,"fecha":"2026-01-01T00:00:00Z"}],"videos":[]}}
                """.formatted(photo, gallery));
        var member = repository.loadDetail(ID).get().orElseThrow();
        assertEquals(HttpCharacterRepository.reportPhoto(member).toString(), member.fotografia());
        assertTrue(member.fotografia().endsWith("/api/v1/multimedia/" + photo + "/contenido"));
        var images = HttpCharacterRepository.galleryItems(member, MediaRepository.Kind.IMAGE);
        assertEquals(List.of(gallery), images.stream().map(MediaRepository.Item::id).toList());
        assertTrue(images.getFirst().reference().endsWith("/api/v1/multimedia/" + gallery + "/contenido"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) member.multimedia().path("imagenes").get(1)).remove("bytes");
        assertThrows(IllegalArgumentException.class, () -> HttpCharacterRepository.galleryItems(member, MediaRepository.Kind.IMAGE));
    }

    @Test
    void usesDisplayedMediaRevisionAndDoesNotRetryAConflict() throws Exception {
        for (String type : List.of("perfil", "galeria", "video")) {
            UUID file = UUID.randomUUID();
            String row = mediaRow(file, type).replace("{", "{\"revision\":7,");
            String data = type.equals("video") ? mediaPayload(List.of(), List.of(row))
                    : mediaPayload(List.of(row), List.of());
            response = uri -> new Response(200, data);
            var item = repository.findMedia(ID).get(5, TimeUnit.SECONDS).getFirst();
            assertEquals(7L, item.revision());
            int before = requests.get();
            response = uri -> new Response(409, "{\"status\":409}");
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> repository.deleteMedia(item).get(5, TimeUnit.SECONDS));
            assertEquals(409, assertInstanceOf(ApiFailure.ResponseException.class, failure.getCause()).failure().status());
            assertEquals("DELETE /api/v1/multimedia/" + file, request.get());
            assertEquals("\"7\"", ifMatch.get());
            assertEquals(before + 1, requests.get());
        }
    }

    @Test
    void refusesInvalidMediaRevisionInsteadOfDowngradingToUnconditionalDelete() {
        for (String value : List.of("0", "-1", "null", "1.5", "\"7\"")) {
            String row = mediaRow(UUID.randomUUID(), "galeria").replace("{", "{\"revision\":" + value + ",");
            response = uri -> new Response(200, mediaPayload(List.of(row), List.of()));
            assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> repository.findMedia(ID).get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void deletesOnlyTheSelectedImageAndVideoThroughTheGenericEndpoint() throws Exception {
        UUID selectedImage = UUID.randomUUID(), otherImage = UUID.randomUUID(), video = UUID.randomUUID();
        var images = new java.util.ArrayList<>(List.of(selectedImage, otherImage));
        var videos = new java.util.ArrayList<>(List.of(video));
        var deletions = new java.util.ArrayList<String>();
        var deleteTags = new java.util.ArrayList<String>();
        String detail = "/api/v1/personajes/" + ID;
        response = uri -> {
            if (request.get().startsWith("DELETE /api/v1/multimedia/")) {
                deletions.add(request.get());
                deleteTags.add(ifMatch.get());
                UUID id = UUID.fromString(uri.substring(uri.lastIndexOf('/') + 1));
                return images.remove(id) || videos.remove(id) ? new Response(204, "")
                        : new Response(404, "{\"status\":404,\"error\":\"MEDIO_NO_ENCONTRADO\"}");
            }
            String media = mediaPayload(images.stream().map(id -> mediaRow(id, "galeria")).toList(),
                    videos.stream().map(id -> mediaRow(id, "video")).toList());
            if (request.get().equals("GET " + detail + "/multimedia")) return new Response(200, media);
            if (request.get().equals("GET " + detail)) return new Response(200, memberWithMedia(media, null));
            return new Response(405, "{}");
        };
        var original = repository.findMedia(ID).get(5, TimeUnit.SECONDS);
        assertEquals(List.of(selectedImage, otherImage, video), original.stream().map(MediaRepository.Item::id).toList());
        assertTrue(original.stream().allMatch(repository::canDelete));
        assertNull(repository.content(original.getFirst()).get().getQuery());
        assertTrue(repository.content(original.getLast()).get().getPath().endsWith(video + "/contenido"));
        assertEquals(4_000L, original.getLast().durationMillis());
        var saved = repository.deleteMedia(original.getFirst()).get(5, TimeUnit.SECONDS);
        assertEquals(List.of(otherImage), HttpCharacterRepository.galleryItems(saved, MediaRepository.Kind.IMAGE)
                .stream().map(MediaRepository.Item::id).toList());
        assertEquals(List.of(video), HttpCharacterRepository.galleryItems(saved, MediaRepository.Kind.VIDEO)
                .stream().map(MediaRepository.Item::id).toList());
        var remaining = repository.deleteMedia(original.getLast()).get(5, TimeUnit.SECONDS);
        assertEquals(List.of(otherImage), HttpCharacterRepository.galleryItems(remaining, MediaRepository.Kind.IMAGE)
                .stream().map(MediaRepository.Item::id).toList());
        assertTrue(HttpCharacterRepository.galleryItems(remaining, MediaRepository.Kind.VIDEO).isEmpty());

        var missing = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.deleteMedia(original.getLast()).get(5, TimeUnit.SECONDS));
        assertEquals(404, assertInstanceOf(ApiFailure.ResponseException.class, missing.getCause()).failure().status());
        assertEquals(List.of("DELETE /api/v1/multimedia/" + selectedImage,
                "DELETE /api/v1/multimedia/" + video, "DELETE /api/v1/multimedia/" + video), deletions);
        assertTrue(deleteTags.stream().allMatch(java.util.Objects::isNull));
    }

    @Test
    void addsReplacesAndDeletesPortraitRefreshingCatalogAndReport(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), gallery = UUID.randomUUID();
        var portrait = new AtomicReference<UUID>();
        var writes = new java.util.ArrayList<String>();
        var writeTags = new java.util.ArrayList<String>();
        var payloads = new java.util.ArrayList<String>();
        var contentTypes = new java.util.ArrayList<String>();
        String detail = "/api/v1/personajes/" + ID;
        String upload = detail + "/multimedia/perfil";
        String catalog = "http://127.0.0.1:" + server.getAddress().getPort() + "/catalogo.png";
        var image = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(3, 5, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "PNG", image);
        java.nio.file.Path file = java.nio.file.Files.write(dir.resolve("foto.png"), image.toByteArray());
        var photoDownloads = new java.util.ArrayList<String>();
        for (String photoPath : List.of("/catalogo.png", "/api/v1/multimedia/" + first + "/contenido",
                "/api/v1/multimedia/" + second + "/contenido")) {
            server.createContext(photoPath, exchange -> {
                try (exchange) {
                    photoDownloads.add(exchange.getRequestURI().getPath());
                    exchange.getResponseHeaders().set("Content-Type", "image/png");
                    exchange.sendResponseHeaders(200, image.size());
                    image.writeTo(exchange.getResponseBody());
                }
            });
        }
        var originalPhoto = new AtomicReference<>(catalog);
        response = uri -> {
            if (request.get().equals("POST " + upload)) {
                writes.add(request.get());
                writeTags.add(ifMatch.get());
                contentTypes.add(contentType.get());
                payloads.add(requestBody.get());
                UUID created = portrait.get() == null ? first : second;
                portrait.set(created);
                return new Response(201, mediaRow(created, "perfil"));
            }
            if (request.get().equals("DELETE /api/v1/multimedia/" + portrait.get())) {
                writes.add(request.get());
                writeTags.add(ifMatch.get());
                portrait.set(null);
                return new Response(204, "");
            }
            if (!request.get().equals("GET " + detail)) return new Response(405, "{}");
            var images = portrait.get() == null ? List.of(mediaRow(gallery, "galeria"))
                    : List.of(mediaRow(portrait.get(), "perfil"), mediaRow(gallery, "galeria"));
            return new Response(200, memberWithMedia(mediaPayload(images, List.of()), originalPhoto.get()));
        };
        var kind = MediaRepository.Kind.PROFILE;
        var added = repository.importMedia(ID, kind, List.of(file), null).get(5, TimeUnit.SECONDS);
        var replacement = repository.importMedia(ID, kind, List.of(file), null).get(5, TimeUnit.SECONDS);
        assertEquals(first, HttpCharacterRepository.galleryItems(added, kind).getFirst().id());
        var current = HttpCharacterRepository.galleryItems(replacement, kind).getFirst();
        assertEquals(second, current.id());
        assertFalse(es.legadoescamado.anuario.reports.ReportPhoto.load(replacement, false).failed());

        var restored = repository.deleteMedia(current).get(5, TimeUnit.SECONDS);
        assertEquals(catalog, restored.fotografia());
        assertTrue(HttpCharacterRepository.galleryItems(restored, kind).isEmpty());
        assertEquals(gallery, HttpCharacterRepository.galleryItems(restored, MediaRepository.Kind.IMAGE).getFirst().id());
        var reportPhoto = es.legadoescamado.anuario.reports.ReportPhoto.load(restored, false);
        assertFalse(reportPhoto.failed());
        assertEquals(5, reportPhoto.image().getHeight());
        assertEquals(List.of("/api/v1/multimedia/" + second + "/contenido", "/catalogo.png"), photoDownloads);
        assertEquals(List.of("POST " + upload, "POST " + upload, "DELETE /api/v1/multimedia/" + second), writes);
        assertTrue(writeTags.stream().allMatch(java.util.Objects::isNull));
        assertTrue(contentTypes.stream().allMatch(value -> value.startsWith("multipart/form-data; boundary=")));
        assertTrue(payloads.stream().allMatch(value -> value.contains("name=\"archivo\"") && value.contains("PNG")));

        originalPhoto.set(null);
        assertNull(repository.loadDetail(ID).get(5, TimeUnit.SECONDS).orElseThrow().fotografia());
        int beforeInvalid = requests.get();
        var catalogOnly = new MediaRepository.Item(null, ID, kind, "Catálogo", catalog, "image/png", 0, null, null);
        assertThrows(java.util.concurrent.ExecutionException.class, () -> repository.deleteMedia(catalogOnly).get());
        assertEquals(beforeInvalid, requests.get());
    }

    @Test
    void addsGalleryImageAndVideoWithOfficialMultipartOperations() throws Exception {
        UUID image = UUID.randomUUID(), video = UUID.randomUUID();
        var images = new java.util.ArrayList<String>();
        var videos = new java.util.ArrayList<String>();
        var posts = new java.util.ArrayList<String>();
        String base = "/api/v1/personajes/" + ID;
        response = uri -> {
            if (request.get().equals("GET " + base)) {
                return new Response(200, memberWithMedia(mediaPayload(images, videos), null));
            }
            if (ifMatch.get() != null || !requestBody.get().contains("name=\"archivo\"")
                    || !contentType.get().startsWith("multipart/form-data; boundary=")) return new Response(400, "{}");
            posts.add(request.get());
            if (request.get().equals("POST " + base + "/multimedia/imagenes")) {
                images.add(mediaRow(image, "galeria"));
                return new Response(201, images.getLast());
            }
            if (request.get().equals("POST " + base + "/multimedia/videos")) {
                videos.add(mediaRow(video, "video"));
                return new Response(201, videos.getLast());
            }
            return new Response(405, "{}");
        };
        var kind = MediaRepository.Kind.IMAGE;
        var clip = MediaRepository.Kind.VIDEO;
        var afterImage = repository.importMedia(ID, kind, List.of(java.nio.file.Path.of(
                "src/test/resources/demo/media/Retrato ilustrado.png")), null).get(5, TimeUnit.SECONDS);
        assertEquals(image, HttpCharacterRepository.galleryItems(afterImage, kind).getFirst().id());
        var afterVideo = repository.importMedia(ID, clip, List.of(java.nio.file.Path.of(
                "src/test/resources/demo/media/Prueba de color.mp4")), null).get(5, TimeUnit.SECONDS);
        assertEquals(video, HttpCharacterRepository.galleryItems(afterVideo, clip).getFirst().id());
        assertEquals(image, HttpCharacterRepository.galleryItems(afterVideo, kind).getFirst().id());
        assertEquals(List.of("POST " + base + "/multimedia/imagenes", "POST " + base + "/multimedia/videos"), posts);
    }

    @Test
    void preservesUploadErrorsFromTheOfficialVideoEndpoint() throws Exception {
        var video = java.nio.file.Path.of("src/test/resources/demo/media/Prueba de color.mp4");
        for (int status : List.of(413, 415, 422)) {
            String code = switch (status) {
                case 413 -> "ARCHIVO_DEMASIADO_GRANDE";
                case 415 -> "FORMATO_DATOS_INVALIDO";
                default -> "VIDEO_DURACION_EXCEDIDA";
            };
            response = uri -> request.get().startsWith("GET ") ? new Response(200, MEMBER)
                    : new Response(status, "{\"status\":%d,\"error\":\"%s\"}".formatted(status, code));
            var error = assertThrows(java.util.concurrent.ExecutionException.class, () -> repository
                    .importMedia(ID, MediaRepository.Kind.VIDEO, List.of(video), null).get(5, TimeUnit.SECONDS));
            var failure = assertInstanceOf(ApiFailure.ResponseException.class, error.getCause()).failure();
            assertEquals(status, failure.status());
            if (status == 422) assertTrue(failure.userMessage().contains("60 segundos"));
            assertEquals("POST /api/v1/personajes/" + ID + "/multimedia/videos", request.get());
            assertNull(ifMatch.get());
        }
        response = uri -> new Response(200, MEMBER.replace("\"Ravenclaw\"", "null"));
        int before = requests.get();
        assertThrows(java.util.concurrent.ExecutionException.class, () -> repository
                .importMedia(ID, MediaRepository.Kind.VIDEO, List.of(video), null).get(5, TimeUnit.SECONDS));
        assertEquals(before + 1, requests.get());
        assertEquals("GET /api/v1/personajes/" + ID, request.get());
    }

    private static String mediaRow(UUID id, String type) {
        boolean video = type.equals("video");
        return """
                {"id":"%s","tipo":"%s","mime":"%s","bytes":100,"fecha":"2026-01-01T00:00:00Z"%s}
                """.formatted(id, type, video ? "video/mp4" : "image/png",
                video ? ",\"duracion_segundos\":4.0" : "").strip();
    }

    private static String mediaPayload(List<String> images, List<String> videos) {
        return "{\"imagenes\":[" + String.join(",", images) + "],\"videos\":[" + String.join(",", videos) + "]}";
    }

    private static String memberWithMedia(String media, String photo) {
        return MEMBER.substring(0, MEMBER.length() - 1) + ",\"imagen_url\":"
                + (photo == null ? "null" : "\"" + photo + "\"") + ",\"multimedia\":" + media + "}";
    }

    @Test
    void mapsCombinedDetailAndHandlesMissingMember() throws Exception {
        response = uri -> new Response(200, MEMBER.substring(0, MEMBER.length() - 1) + """
                ,"nacimiento":"1980-07-31","nacimiento_provisional":"July 1980",
                "nacionalidad":["Británica"],"nacionalidad_provisional":"British",
                "magia":{"patronus":"Ciervo","varitas":["Acebo"],"historia":"Historia","revision":2},
                "ubicacion_muggle":{"latitud":"0.000000","longitud":"0.000000","nombre_lugar":"Océano"}}
                """);
        var member = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        assertEquals("GET /api/v1/personajes/" + ID, request.get());
        assertEquals("Profesor", member.rol());
        assertEquals(LocalDate.of(1980, 7, 31), member.nacimientoConfirmado());
        assertEquals(List.of("Británica"), member.nacionalidadesConfirmadas());
        assertEquals("Ciervo", member.magia().patronus());
        assertEquals(List.of("Acebo"), member.magia().varitas());
        assertEquals("Historia", member.magia().historia());
        assertEquals(java.math.BigInteger.TWO, member.magicRevision());
        assertEquals(CharacterProfile.MagicRead.COMPLETE, member.magicRead());
        assertEquals("0.000000, 0.000000", member.ubicacionMuggle().coordinates());
        response = uri -> new Response(404, "{}");
        assertTrue(repository.findById(ID).get(5, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void distinguishesMissingEmptyAndPartialMagicFromInvalidResponses() throws Exception {
        response = uri -> new Response(200, MEMBER);
        assertEquals(CharacterProfile.MagicRead.OMITTED, repository.loadDetail(ID).get().orElseThrow().magicRead());

        String prefix = MEMBER.substring(0, MEMBER.length() - 1) + ",\"magia\":";
        response = uri -> new Response(200, prefix + "null}");
        var absent = repository.loadDetail(ID).get().orElseThrow();
        assertEquals(CharacterProfile.MagicRead.ABSENT, absent.magicRead());
        assertNull(absent.magia());

        response = uri -> new Response(200, prefix + """
                {"patronus":"","historia":"","revision":9223372036854775808}}
                """);
        var empty = repository.loadDetail(ID).get().orElseThrow();
        assertEquals(CharacterProfile.MagicRead.COMPLETE, empty.magicRead());
        assertTrue(empty.magia().empty());
        assertEquals(new java.math.BigInteger("9223372036854775808"), empty.magicRevision());

        response = uri -> new Response(200, prefix + """
                {"patronus":"Nutria","varitas":["Vid","Vid"]}}
                """);
        var partial = repository.loadDetail(ID).get().orElseThrow();
        assertEquals(CharacterProfile.MagicRead.PARTIAL, partial.magicRead());
        assertNull(partial.magicRevision());
        assertEquals("Nutria", partial.magia().patronus());
        assertEquals(List.of("Vid", "Vid"), partial.magia().varitas());

        for (String invalid : List.of("[]", "{\"revision\":0}", "{\"revision\":1.5}",
                "{\"patronus\":null}", "{\"varitas\":[42]}")) {
            response = uri -> new Response(200, prefix + invalid + "}");
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> repository.loadDetail(ID).get(5, TimeUnit.SECONDS));
            assertInstanceOf(ApiClient.ProtocolFailure.class, failure.getCause());
        }
    }

    @Test
    void distinguishesEmptyResultFromServerAndTransportErrors() throws Exception {
        var query = new CharacterRepository.Query("", null, 0, 20, List.of());
        response = uri -> new Response(200, page(1, 20, 0, 0, ""));
        assertTrue(repository.search(query).get(5, TimeUnit.SECONDS).items().isEmpty());
        response = uri -> new Response(503, "{}");
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.search(query).get(5, TimeUnit.SECONDS));
        var apiFailure = assertInstanceOf(ApiFailure.ResponseException.class, failure.getCause());
        assertEquals("http-repository-test", apiFailure.failure().requestId());
        server.stop(0);
        failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.search(query).get(5, TimeUnit.SECONDS));
        assertEquals("No se pudo conectar con FastAPI.", failure.getCause().getMessage());
    }

    private static String page(int page, int size, int total, int totalPages, String items) {
        return "{\"page\":%d,\"size\":%d,\"total\":%d,\"total_pages\":%d,\"items\":[%s]}"
                .formatted(page, size, total, totalPages, items);
    }

    @Test
    void rejectsMalformedPageAndDistinguishesTimeoutFromHttpError() throws Exception {
        response = uri -> new Response(200, page(1, 20, 9, 0, ""));
        var query = new CharacterRepository.Query("nombre", null, 0, 20, List.of());
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.search(query).get(6, TimeUnit.SECONDS));
        assertTrue(failure.getCause().getMessage().contains("datos incompatibles"));
        response = uri -> {
            try { Thread.sleep(4500); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            return new Response(200, page(1, 20, 0, 0, ""));
        };
        failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.search(query).get(6, TimeUnit.SECONDS));
        assertInstanceOf(ApiClient.OperationTimeout.class, failure.getCause());
    }

    @Test
    void reportsMissingMemberAndUnavailableTransportWhenDeleting() throws Exception {
        response = uri -> new Response(200, MEMBER);
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        response = uri -> new Response(404, "{}");
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.delete(original).get(5, TimeUnit.SECONDS));
        assertEquals(404, assertInstanceOf(ApiFailure.ResponseException.class, failure.getCause()).failure().status());
        assertEquals("DELETE /api/v1/personajes/" + ID, request.get());
        server.stop(0);
        failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.delete(original).get(5, TimeUnit.SECONDS));
        assertEquals("No se pudo conectar con FastAPI.", failure.getCause().getMessage());
    }

    @Test
    void readsNewConfigurationOnTheNextRequestAndRejectsAnOldServerVersion() throws Exception {
        var url = new AtomicReference<>("http://127.0.0.1:" + server.getAddress().getPort());
        var dynamic = new HttpCharacterRepository(new ApiClient(), url::get);
        response = uri -> new Response(200, MEMBER);
        var original = dynamic.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var elsewhere = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        elsewhere.createContext("/api/v1/personajes", exchange -> {
            try (exchange) {
                var json = MEMBER.replace("Éloïse", "Otro servidor").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        elsewhere.start();
        try {
            url.set("http://127.0.0.1:" + elsewhere.getAddress().getPort());
            assertEquals("Otro servidor", dynamic.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow().nombre());
            var edit = original.withMemberDetails("Otro nombre", original.house(), original.rol(), null, List.of());
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> dynamic.update(original, edit).get(5, TimeUnit.SECONDS));
            assertTrue(failure.getCause().getMessage().contains("API configurada"));
            assertEquals(1, requests.get());
        } finally {
            elsewhere.stop(0);
        }
    }

    @Test
    void writesSingleFieldsWithVersionAndRetainsNonEditableData() throws Exception {
        var mapper = new ObjectMapper();
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.put("version", 1).put("nacimiento_provisional", "July 1980")
                .put("nacionalidad_provisional", "British").putArray("alias").add("The Alias");
        etag.set(null);
        response = uri -> new Response(200, row.toString());
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var changes = List.of(
                original.withMemberDetails(original.nombre(), CharacterProfile.House.GRYFFINDOR, original.rol(),
                        null, List.of()),
                original.withMemberDetails("Otro nombre", original.casa(), original.rol(), null, List.of()),
                original.withMemberDetails(original.nombre(), original.casa(), "Director", null, List.of()),
                original.withMemberDetails(original.nombre(), original.casa(), original.rol(),
                        LocalDate.of(1980, 6, 5), List.of()),
                original.withMemberDetails(original.nombre(), original.casa(), original.rol(), null,
                        List.of("GB", "IE")));
        var expected = List.of("{\"casa\":\"Gryffindor\"}", "{\"nombre\":\"Otro nombre\"}", "{\"rol\":\"Director\"}",
                "{\"nacimiento\":\"1980-06-05\",\"nacimiento_provisional\":null}", "{\"nacionalidad\":[\"Británica\",\"Irlandesa\"]}");
        for (int index = 0; index < changes.size(); index++) {
            boolean confirming = changes.get(index).nacimientoConfirmado() != null;
            var reply = row.deepCopy();
            if (confirming) reply.put("nacimiento","1980-06-05").putNull("nacimiento_provisional");
            response = uri -> new Response(200, reply.toString());
            var saved = repository.update(original, changes.get(index)).get(5, TimeUnit.SECONDS);
            assertEquals(mapper.readTree(expected.get(index)), mapper.readTree(requestBody.get()));
            assertJsonWrite();
            assertEquals("\"1\"", ifMatch.get());
            assertEquals(List.of("The Alias"), saved.alias());
            assertEquals(confirming ? null : "July 1980", saved.nacimiento());
            assertEquals("British", saved.nacionalidad());
        }
        int sent = requests.get();
        assertEquals(original, repository.update(original, original).get(5, TimeUnit.SECONDS));
        assertEquals(sent, requests.get());
        response = uri -> new Response(409, "{}");
        var conflict = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.update(original, changes.getFirst()).get(5, TimeUnit.SECONDS));
        assertEquals(409, assertInstanceOf(ApiFailure.ResponseException.class, conflict.getCause()).failure().status());
        assertEquals(sent + 1, requests.get());
    }

    private void assertJsonWrite() {
        assertEquals("application/json", contentType.get());
        int bytes = requestBody.get().getBytes(StandardCharsets.UTF_8).length;
        assertTrue(bytes > 0);
        assertEquals(Integer.toString(bytes), contentLength.get());
        assertNull(upgrade.get(), "El servidor pierde el cuerpo si el cliente intenta negociar h2c");
        assertNull(http2Settings.get());
    }

    @Test
    void exposesValidationFieldAndRequestReferenceWithoutEchoingTheErrorBody() throws Exception {
        response = uri -> new Response(422, """
                {"status":422,"error":"ERROR_VALIDACION","message":"Petición inválida. casa: internal-value",
                 "request_id":"fixture-reference"}
                """);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.findById(ID).get(5, TimeUnit.SECONDS));
        var details = assertInstanceOf(ApiFailure.ResponseException.class, failure.getCause()).failure();
        assertEquals(422, details.status());
        assertEquals("Revisa casa. Referencia de petición: fixture-reference", details.diagnostic());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "anuario.api.real-test", matches = "true")
    void readsConfiguredFastApiWithoutWritingRecords() throws Exception {
        var url = ApiConfiguration.readUrl(ApiConfiguration.settingsFile(), ApiConfiguration.configuredUrl());
        var client = new ApiClient();
        assertTrue(client.checkHealth(ApiConfiguration.parse(url))
                .get(5, TimeUnit.SECONDS).available());
        var real = new HttpCharacterRepository(client, () -> url);
        var page = real.search(new CharacterRepository.Query("", null, 0, 1, List.of())).get(5, TimeUnit.SECONDS);
        assertTrue(page.total() > 0);
        var summary = page.items().getFirst();
        var role = MemberEligibility.Role.fromLabel(summary.rol());
        String query = summary.nombre().toUpperCase(java.util.Locale.ROOT).replace('A', 'Á')
                .replace('E', 'É').replace('I', 'Í').replace('O', 'Ó').replace('U', 'Ú');
        var filtered = real.search(new CharacterRepository.Query(query, summary.house(), role,
                0, 10, List.of(), summary.especie())).get(5, TimeUnit.SECONDS);
        assertTrue(filtered.items().stream().anyMatch(row -> row.id().equals(summary.id())));
        var detail = real.findById(summary.id()).get(5, TimeUnit.SECONDS).orElseThrow();
        assertEquals(summary.id(), detail.id());
        assertNotNull(detail.remoteVersion().etag());
        assertTrue(detail.multimedia().path("imagenes").isArray());
        if (page.total() > 1) {
            var next = real.search(new CharacterRepository.Query("", null, 1, 1, List.of())).get(5, TimeUnit.SECONDS);
            assertEquals(page.total(), next.total());
            assertNotEquals(summary.id(), next.items().getFirst().id());
        }
    }

    @Test
    void createsAndPatchesOnlyChangedFieldsThenDeletesWithoutIfMatch() throws Exception {
        var mapper = new ObjectMapper();
        var draft = new CharacterProfile(UUID.randomUUID(), "Éloïse", CharacterProfile.House.RAVENCLAW,
                "Profesor", null, null, null, null, null, null, null, null, null,
                List.of(), LocalDate.of(1980, 7, 31), List.of("GB", "IE"));
        var registered = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        registered.put("nacimiento", "1980-07-31").putArray("nacionalidad").add("Británica").add("Irlandesa");
        response = uri -> new Response(201, registered.toString());
        var created = repository.save(draft).get(5, TimeUnit.SECONDS);
        assertEquals(ID, created.id());
        assertEquals("POST /api/v1/personajes", request.get());
        assertJsonWrite();
        assertEquals(mapper.readTree("""
                {"nombre":"Éloïse","casa":"Ravenclaw","rol":"Profesor","nacimiento":"1980-07-31","nacionalidad":["Británica","Irlandesa"]}
                """), mapper.readTree(requestBody.get()));
        assertNull(ifMatch.get());

        etag.set("\"2\"");
        response = uri -> new Response(200, MEMBER);
        var edited = created.withMemberDetails(created.nombre(), created.casa(), created.rol(), null, List.of());
        var saved = repository.update(created, edited).get(5, TimeUnit.SECONDS);
        assertEquals("PATCH /api/v1/personajes/" + ID, request.get());
        assertEquals("\"1\"", ifMatch.get());
        assertEquals(mapper.readTree("{\"nacimiento\":null,\"nacionalidad\":[]}"), mapper.readTree(requestBody.get()));

        response = uri -> new Response(204, "");
        repository.delete(saved).get(5, TimeUnit.SECONDS);
        assertEquals("DELETE /api/v1/personajes/" + ID, request.get());
        assertNull(ifMatch.get());
        assertEquals("", requestBody.get());
    }

    @Test
    void createsEditsAndClearsLocationWithTheVersionOfEachDisplayedProfile() throws Exception {
        response = uri -> new Response(200, MEMBER);
        var original = repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        var firstPlace = new CharacterProfile.Ubicacion(CharacterProfile.Ubicacion.coordinate("10", 90),
                CharacterProfile.Ubicacion.coordinate("10", 180), "Prueba");
        var moved = new CharacterProfile.Ubicacion(firstPlace.latitud(), firstPlace.longitud(), "Otro lugar");
        var mapper = new ObjectMapper();
        etag.set("\"2\"");
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(MEMBER);
        row.set("ubicacion_muggle", mapper.valueToTree(firstPlace));
        response = uri -> new Response(200, row.toString());
        var added = repository.changeLocation(original, null, firstPlace).get(5, TimeUnit.SECONDS);
        assertEquals("PUT /api/v1/personajes/" + ID + "/ubicacion", request.get());
        assertEquals("\"1\"", ifMatch.get());
        assertEquals(mapper.readTree("""
                {"latitud":10.000000,"longitud":10.000000,"nombre_lugar":"Prueba"}
                """), mapper.readTree(requestBody.get()));
        assertJsonWrite();
        assertEquals(firstPlace, added.ubicacionMuggle());

        etag.set("\"3\"");
        repository.findById(ID).get(5, TimeUnit.SECONDS).orElseThrow();
        response = uri -> new Response(409, "{}");
        var conflict = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> repository.changeLocation(added, firstPlace, moved).get(5, TimeUnit.SECONDS));
        assertEquals(409, assertInstanceOf(ApiFailure.ResponseException.class, conflict.getCause()).failure().status());
        assertEquals("\"2\"", ifMatch.get());
        assertEquals(firstPlace, added.ubicacionMuggle());

        etag.set("\"3\"");
        row.set("ubicacion_muggle", mapper.valueToTree(moved));
        response = uri -> new Response(200, row.toString());
        var changed = repository.changeLocation(added, firstPlace, moved).get(5, TimeUnit.SECONDS);
        assertEquals(moved, changed.ubicacionMuggle());
        assertEquals("\"2\"", ifMatch.get());

        etag.set("\"4\"");
        row.putNull("ubicacion_muggle");
        var cleared = repository.changeLocation(changed, moved, null).get(5, TimeUnit.SECONDS);
        assertNull(cleared.ubicacionMuggle());
        assertEquals("\"3\"", ifMatch.get());
        assertEquals("null", requestBody.get());
    }
}
