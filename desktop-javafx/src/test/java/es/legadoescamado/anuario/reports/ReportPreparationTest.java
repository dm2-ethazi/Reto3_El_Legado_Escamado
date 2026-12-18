package es.legadoescamado.anuario.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.HttpCharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ReportPreparationTest {
    private static final String PATH = "/api/v1/personajes";
    private static final String COMBINED = "size=100&nombre=%C3%81lias&casa=Gryffindor&rol=Estudiante&especie=Human";
    private static final CharacterRepository.Query FILTERS = new CharacterRepository.Query("Álias", House.GRYFFINDOR,
            Role.STUDENT, 4, 5, List.of(), "Human", CharacterRepository.SpeciesMatch.EXACT);

    @Test
    void allFilteredPagesAndOnlyEligibleDetailsAreFetchedWithLimitedConcurrency() throws Exception {
        try (var api = new Fixture(Scenario.NORMAL)) {
            var progress = new ArrayList<String>();
            var result = api.preparation().listing(FILTERS, progress::add);
            assertEquals(102, result.size());
            assertEquals("Miembro 001", result.getFirst().getName());
            assertEquals("Miembro 103", result.getLast().getName());
            assertEquals("Descripción 001", result.getFirst().getDescription());
            assertEquals("No registrado", result.getLast().getDescription());
            assertEquals(List.of(COMBINED + "&page=1", COMBINED + "&page=2",
                    COMBINED + "&page=1", COMBINED + "&page=2"), new ArrayList<>(api.queries));
            assertEquals(102, api.details.size());
            assertEquals(102, api.details.stream().distinct().count());
            assertFalse(api.details.contains(id(50)));
            assertTrue(api.maximum.get() >= 2 && api.maximum.get() <= 4, "máximo: " + api.maximum);
            assertTrue(progress.stream().anyMatch(text -> text.contains("102 de 102")));
        }
    }

    @Test
    void incompleteDuplicateAndChangedListingsFailInsteadOfProducingAPartialReport() throws Exception {
        for (var scenario : List.of(Scenario.SHORT, Scenario.DUPLICATE, Scenario.CHANGED)) {
            try (var api = new Fixture(scenario)) {
                var failure = assertThrows(ReportPreparation.Unavailable.class,
                        () -> api.preparation().listing(FILTERS, ignored -> {}), scenario.name());
                assertTrue(failure.getMessage().contains("incompleto"));
            }
        }
    }

    @Test
    void emptyDoesNotRequestDetailsAndBaseXFailureStopsGeneration() throws Exception {
        try (var api = new Fixture(Scenario.EMPTY)) {
            assertTrue(api.preparation().listing(FILTERS, ignored -> {}).isEmpty());
            assertTrue(api.details.isEmpty());
        }
        try (var api = new Fixture(Scenario.BASEX)) {
            var prep = api.preparation();
            var listing = assertThrows(ReportPreparation.Unavailable.class, () -> prep.listing(FILTERS, ignored -> {}));
            assertTrue(listing.getMessage().contains("descripciones"));
            assertBaseX(listing.getCause());
            assertBaseX(assertThrows(ExecutionException.class, () -> prep.individual(id(1))));
        }
    }

    @Test
    void reportsUseOnlyTheApiProfileImageReference() throws Exception {
        try (var api = new Fixture(Scenario.PHOTO)) {
            var profile = api.preparation().individual(id(1)).profile();
            var photo = ReportPhoto.load(profile, false);
            assertFalse(photo.failed());
            assertEquals(24, photo.image().getWidth());
            assertEquals(36, photo.image().getHeight());
        }
        try (var api = new Fixture(Scenario.FOREIGN_PHOTO)) {
            assertTrue(ReportPhoto.load(api.preparation().individual(id(1)).profile(), false).failed());
        }
    }

    @Test
    void individualPdfReadsTheCurrentMagicAndKeepsPartialDataVisible(@TempDir Path temp) throws Exception {
        try (var api = new Fixture(Scenario.MAGIC)) {
            var preparation = api.preparation();
            var jasper = new JasperReportsService();
            var first = preparation.individual(id(1));
            var photo = ReportPhoto.load(first.profile(), false);
            assertFalse(photo.failed());
            assertNotNull(photo.image());
            assertEquals(java.math.BigInteger.TWO, first.profile().magicRevision());
            assertEquals("Ciervo", first.getPatronus());
            assertEquals("Acebo y pluma de fénix", first.getWands());

            var second = preparation.individual(id(1));
            assertEquals("Nutria", second.getPatronus());
            assertEquals("Sin confirmar (respuesta parcial)", second.getWands());
            assertEquals(first.profile().nombre(), second.profile().nombre());
            assertEquals(first.profile().fotografia(), second.profile().fotografia());
            var path = temp.resolve("ficha-recargada.pdf");
            jasper.individual(second, photo.image(), false).export(path, false);
            try (var pdf = org.apache.pdfbox.Loader.loadPDF(path.toFile())) {
                var text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
                assertTrue(text.contains("Nutria"));
                assertTrue(text.contains("Sin confirmar (respuesta parcial)"));
                assertFalse(text.contains("Ciervo"));
            }
        }
    }

    @Test
    void individualUsesExistingFandomCacheWithoutNewNetworkRequest(@TempDir Path temp) throws Exception {
        String previousHome = System.getProperty("user.home");
        String url = "https://static.wikia.nocookie.net/harrypotter/images/a/ab/foto-prueba.png";
        try (var api = new Fixture(Scenario.FANDOM_PHOTO)) {
            System.setProperty("user.home", temp.toString());
            var cache = es.legadoescamado.anuario.characters.ProfilePhotoCache.directory();
            java.nio.file.Files.createDirectories(cache);
            var file = cache.resolve(es.legadoescamado.anuario.characters.ProfilePhotoCache.key(url) + ".png");
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(24, 36, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", file.toFile());
            var photo = ReportPhoto.load(api.preparation().individual(id(1)).profile(), false);
            assertFalse(photo.failed());
            assertEquals(24, photo.image().getWidth());
            assertEquals(36, photo.image().getHeight());
        } finally {
            System.setProperty("user.home", previousHome);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "anuario.reports.real-url", matches = "https?://.+")
    void configuredFastApiGeneratesBothDocumentsUsingGetOnly(@TempDir Path temp) throws Exception {
        var repository = new HttpCharacterRepository(new ApiClient(), () -> System.getProperty("anuario.reports.real-url"));
        var firstPage = repository.search(new CharacterRepository.Query("", null, null, 0, 1, List.of())).get();
        if (firstPage.total() > 1) {
            var secondPage = repository.search(new CharacterRepository.Query("", null, null, 1, 1, List.of())).get();
            assertEquals(1, secondPage.sourceRows().size());
            assertNotEquals(firstPage.sourceRows().getFirst().id(), secondPage.sourceRows().getFirst().id());
        }
        var candidates = repository.search(
                new CharacterRepository.Query("", null, Role.STUDENT, 0, 100, List.of())).get().items();
        org.junit.jupiter.api.Assumptions.assumeFalse(candidates.isEmpty(),
                "La API accesible no dispone de estudiantes elegibles para esta prueba.");
        String magicId = System.getProperty("anuario.reports.magic-id");
        var first = magicId == null ? candidates.getFirst()
                : repository.loadDetail(UUID.fromString(magicId)).get().orElseThrow();
        var filters = new CharacterRepository.Query(first.nombre(), first.house(), Role.fromLabel(first.rol()),
                0, 1, List.of(), first.especie());
        var prep = new ReportPreparation(repository);
        var member = prep.individual(first.id());
        assertEquals(first.id(), member.profile().id());
        if (magicId != null) {
            assertNotNull(member.profile().magicRevision());
            assertNotNull(member.profile().magia());
            assertFalse(member.profile().magia().empty());
        }
        var list = prep.listing(filters, ignored -> {});
        assertTrue(list.stream().anyMatch(row -> row.profile().id().equals(first.id())));
        var jasper = new JasperReportsService();
        var photo = ReportPhoto.load(member.profile(), false);
        assertFalse(photo.failed());
        var individual = jasper.individual(member, photo.image(), false);
        var listing = jasper.listing(list, ReportData.filters(filters), false);
        individual.export(temp.resolve(individual.filename()), false);
        listing.export(temp.resolve(listing.filename()), false);
        assertTrue(individual.previewPage(0).length > 1000);
        assertTrue(listing.previewPage(0).length > 1000);
    }

    private static void assertBaseX(Throwable thrown) {
        var failure = assertInstanceOf(ExecutionException.class, thrown);
        assertEquals("BaseX no disponible.", ApiFailure.serviceIssue(failure.getCause()).orElseThrow().detail());
    }

    private enum Scenario { NORMAL, SHORT, DUPLICATE, CHANGED, EMPTY, BASEX, PHOTO, FOREIGN_PHOTO, FANDOM_PHOTO, MAGIC }

    private static final class Fixture implements AutoCloseable {
        private final ObjectMapper json = new ObjectMapper();
        private final java.util.concurrent.ExecutorService executor = Executors.newFixedThreadPool(6);
        private final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        private final Scenario scenario;
        private final AtomicInteger pageRequests = new AtomicInteger();
        private final AtomicInteger active = new AtomicInteger();
        private final AtomicInteger maximum = new AtomicInteger();
        private final ConcurrentLinkedQueue<UUID> details = new ConcurrentLinkedQueue<>();
        private final ConcurrentLinkedQueue<String> queries = new ConcurrentLinkedQueue<>();

        Fixture(Scenario scenario) throws IOException {
            this.scenario = scenario;
            server.setExecutor(executor);
            server.createContext(PATH, this::read);
            server.createContext("/foto-prueba.png", exchange -> {
                try (exchange; var bytes = new java.io.ByteArrayOutputStream()) {
                    javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(24, 36, java.awt.image.BufferedImage.TYPE_INT_RGB),
                            "png", bytes);
                    send(exchange, 200, bytes.toByteArray());
                }
            });
            server.start();
        }

        ReportPreparation preparation() {
            return new ReportPreparation(new HttpCharacterRepository(new ApiClient(),
                    () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/"));
        }

        private void read(HttpExchange exchange) throws IOException {
            try (exchange) {
                if (!exchange.getRequestMethod().equals("GET")) {
                    send(exchange, 405, new byte[0]);
                    return;
                }
                var uri = exchange.getRequestURI();
                if (uri.getPath().equals(PATH)) {
                    queries.add(uri.getRawQuery());
                    int call = pageRequests.incrementAndGet();
                    int page = uri.getRawQuery().endsWith("page=2") ? 2 : 1;
                    int total = scenario == Scenario.EMPTY ? 0 : 103;
                    ObjectNode data = json.createObjectNode().put("page", page).put("size", 100)
                            .put("total", total).put("total_pages", total == 0 ? 0 : 2);
                    var items = data.putArray("items");
                    int end = page == 2 && scenario == Scenario.SHORT ? 102 : Math.min(page * 100, total);
                    for (int i = (page - 1) * 100 + 1; i <= end; i++) {
                        int index = page == 2 && i == 101 && scenario == Scenario.DUPLICATE ? 100 : i;
                        var row = summary(scenario == Scenario.NORMAL ? total + 1 - index : index);
                        if (call > 2 && i == 1 && scenario == Scenario.CHANGED) row.put("version", 2);
                        items.add(row);
                    }
                    send(exchange, 200, json.writeValueAsBytes(data));
                } else {
                    UUID id = UUID.fromString(uri.getPath().substring(PATH.length() + 1));
                    details.add(id);
                    int count = active.incrementAndGet();
                    maximum.accumulateAndGet(count, Math::max);
                    try {
                        Thread.sleep(15);
                        if (scenario == Scenario.BASEX) {
                            send(exchange, 503, json.writeValueAsBytes(json.createObjectNode().put("status", 503)
                                    .put("error", "SERVICIO_NO_DISPONIBLE").put("message", "No se pudo conectar con BaseX.")));
                        } else {
                            int number = (int) id.getLeastSignificantBits();
                            var full = summary(number);
                            if (number == 103) full.putNull("descripcion");
                            else full.put("descripcion", "Descripción %03d".formatted(number));
                            if (scenario == Scenario.PHOTO) full.put("imagen_url", "/foto-prueba.png");
                            if (scenario == Scenario.MAGIC) {
                                full.put("imagen_url", "/foto-prueba.png");
                                var magic = full.putObject("magia");
                                if (details.size() == 1) {
                                    magic.put("patronus", "Ciervo").put("historia", "Historia").put("revision", 2)
                                            .putArray("varitas").add("Acebo y pluma de fénix");
                                } else {
                                    magic.put("patronus", "Nutria");
                                }
                            }
                            if (scenario == Scenario.FANDOM_PHOTO) full.put("imagen_url", "https://static.wikia.nocookie.net/harrypotter/images/a/ab/foto-prueba.png");
                            if (scenario == Scenario.FOREIGN_PHOTO) full.put("imagen_url", "https://example.invalid/foto.png");
                            send(exchange, 200, json.writeValueAsBytes(full));
                        }
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    } finally {
                        active.decrementAndGet();
                    }
                }
            }
        }

        private static void send(HttpExchange exchange, int code, byte[] bytes) throws IOException {
            exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes);
        }

        private ObjectNode summary(int i) {
            var row = json.createObjectNode().put("id", id(i).toString()).put("nombre", "Miembro %03d".formatted(i))
                    .put("rol", "Estudiante").put("especie", "Human").put("version", 1);
            return i == 50 ? row.putNull("casa") : row.put("casa", "Gryffindor");
        }

        @Override public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private static UUID id(int i) { return new UUID(0, i); }
}
