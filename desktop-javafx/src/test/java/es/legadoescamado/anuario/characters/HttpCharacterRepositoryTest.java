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
        server.createContext("/api/v1/personajes", exchange -> {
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
    void encodesExactSpeciesAndRejectsAnUnsupportedNullFilterBeforeSending() throws Exception {
        response = uri -> new Response(200, page(1, 10, 0, 0, ""));
        var values = java.util.Map.of(
                "Human (werewolf)", "Human+%28werewolf%29",
                "Half-human/half-giant", "Half-human%2Fhalf-giant",
                "Human (formerly), Ghost", "Human+%28formerly%29%2C+Ghost");
        for (var entry : values.entrySet()) {
            repository.search(new CharacterRepository.Query("Álias", CharacterProfile.House.GRYFFINDOR,
                    MemberEligibility.Role.STUDENT, 0, 10, List.of(), entry.getKey())).get(5, TimeUnit.SECONDS);
            assertEquals("GET /api/v1/personajes?size=10&q=%C3%81lias&casa=Gryffindor&rol=Estudiante&especie="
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
        assertEquals("GET /api/v1/personajes?size=1&q=%C3%89+%26+alias&casa=Ravenclaw&rol=Profesor&especie=Humana&page=2",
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
        assertEquals("Océano", member.ubicacionMuggle().nombre());
        assertEquals(0, member.ubicacionMuggle().latitud().signum());
        assertEquals(0, member.ubicacionMuggle().longitud().signum());
        response = uri -> new Response(404, "{}");
        assertTrue(repository.findById(ID).get(5, TimeUnit.SECONDS).isEmpty());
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
                "{\"nacimiento\":\"1980-06-05\"}", "{\"nacionalidad\":[\"Británica\",\"Irlandesa\"]}");
        for (int index = 0; index < changes.size(); index++) {
            var saved = repository.update(original, changes.get(index)).get(5, TimeUnit.SECONDS);
            assertEquals(mapper.readTree(expected.get(index)), mapper.readTree(requestBody.get()));
            assertJsonWrite();
            assertEquals("\"1\"", ifMatch.get());
            assertEquals(List.of("The Alias"), saved.alias());
            assertEquals("July 1980", saved.nacimiento());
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


}
