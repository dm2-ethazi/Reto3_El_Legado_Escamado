package es.legadoescamado.anuario.reports;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.MockCharacterRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ReportPdfTest {
    @TempDir Path temp;
    private static final JasperReportsService REPORTS = new JasperReportsService();

    @Test
    void individualWithProfilePhotoUsesNineFieldsAndKeepsLongWandsAcrossPages() throws Exception {
        var wands = IntStream.rangeClosed(1, 150).mapToObj(index -> "Varita de endrino %03d".formatted(index)).toList();
        var member = profile("Iñaki Žižek", CharacterProfile.House.RAVENCLAW, "Human",
                "DESCRIPCIÓN PRIVADA", "Invierno de 1981", "No usar este dato", null,
                List.of("Española", "Francesa"), new CharacterProfile.Magia("Cierva plateada", wands, "HISTORIA PRIVADA"),
                "/demo/media/Retrato ilustrado.png");
        var photo = ReportPhoto.load(member, true);
        assertFalse(photo.failed());
        assertNotNull(photo.image());
        var pdf = REPORTS.individual(new ReportData.Member(member), photo.image(), true);
        try (var document = open(pdf, "ficha_con_foto")) {
            assertA4(document, false);
            var text = new PDFTextStripper().getText(document);
            for (var field : List.of("Nombre", "Casa", "Rol", "Nacimiento", "Nacionalidad", "Especie", "Género", "Patronus", "Varita(s)")) {
                assertTrue(text.contains(field), field + "\n" + text);
            }
            for (var expected : List.of("Iñaki Žižek", "Invierno de 1981 (sin confirmar)", "Española", "Francesa",
                    "Humano", "Cierva plateada", "Datos de demostración", "Página 2")) {
                assertTrue(text.contains(expected), expected);
            }
            for (var wand : wands) assertTrue(text.contains(wand), wand);
            assertTrue(text.replace("\r\n", "\n").contains("001\nVarita"), text);
            assertFalse(text.matches("(?s).*(?:PRIVADA|DNI|GPS|Galería|UUID|No usar este dato).*"), text);
            assertEquals(document.getNumberOfPages() + 2, imageCount(document));
            assertTrue(document.getNumberOfPages() > 1);
            assertPageNumbers(document);
            assertWatermarkOnEveryPage(document);
            assertTrue(document.getPage(0).getResources().getFontNames().iterator().hasNext());
            for (var key : document.getPage(0).getResources().getFontNames()) {
                assertTrue(document.getPage(0).getResources().getFont(key).isEmbedded());
            }
        }
        byte[] raster = pdf.previewPage(0);
        assertEquals((byte) 0x89, raster[0]);
    }

    @Test
    void individualWithoutPhotoDistinguishesConfirmedAndMissingFields() throws Exception {
        var member = profile("Éloïse Núñez", null, "Linaje ártico (mixto)", null, "No usar",
                "Vínculo provisional", LocalDate.of(1979, 2, 4), List.of(), null, null);
        var photo = ReportPhoto.load(member, true);
        assertFalse(photo.failed());
        assertNull(photo.image());
        assertTrue(ReportPhoto.load(profile("Rota", null, null, null, null, null, null, List.of(),
                null, "/demo/media/archivo-inexistente.png"), true).failed());
        try (var document = open(REPORTS.individual(new ReportData.Member(member), null, false), "ficha_sin_foto")) {
            var text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("Sin casa"));
            assertTrue(text.contains("04/02/1979"));
            assertTrue(text.contains("Vínculo provisional (sin confirmar)"));
            assertTrue(text.contains("Linaje ártico (mixto)"));
            assertEquals(3, text.split("No registrado", -1).length - 1);
            assertFalse(text.contains("No usar"));
            assertFalse(text.contains("Datos de demostración"));
            assertEquals(2, imageCount(document));
        }
    }

    @Test
    void demoListingMatchesCombinedFiltersAndHasRepeatedHeadingsAndSafeDescription() throws Exception {
        var repository = new MockCharacterRepository(temp.resolve("demo.json"));
        var filters = new CharacterRepository.Query("Harry", CharacterProfile.House.GRYFFINDOR,
                MemberEligibility.Role.STUDENT, 2, 5, List.of(), "Human", CharacterRepository.SpeciesMatch.CATALOG);
        var result = new ReportPreparation(repository).listing(filters, ignored -> {});
        assertTrue(result.stream().anyMatch(member -> member.getName().equals("Harry Potter")));
        assertTrue(result.stream().allMatch(member -> member.getHouse().equals("Gryffindor")));
        assertFalse(Files.exists(temp.resolve("demo.json")));

        var rows = IntStream.rangeClosed(1, 24).mapToObj(i -> new ReportData.Member(profile(
                "Miembro de prueba %02d".formatted(i), CharacterProfile.House.GRYFFINDOR, "Human",
                "Descripción con eñe y salto de línea.\n" + "Texto extenso para recortar dentro de la columna. ".repeat(100)
                        + "FINAL EXCLUIDO",
                null, null, null, List.of(), null, "/demo/media/Retrato ilustrado.png"))).toList();
        var pdf = REPORTS.listing(rows, ReportData.filters(filters), true);
        try (var document = open(pdf, "listado_personajes")) {
            assertA4(document, true);
            assertEquals(4, document.getNumberOfPages());
            assertWatermarkOnEveryPage(document);
            var stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            assertTrue(text.contains("Resultados: 24"));
            assertTrue(text.contains("Nombre: Harry") && text.contains("Casa: Gryffindor")
                    && text.contains("Rol: Estudiante") && text.contains("Especie: Humano"));
            for (var row : rows) assertEquals(1, text.split(row.getName(), -1).length - 1);
            assertFalse(text.contains("FINAL EXCLUIDO"));
            assertTrue(text.contains("…"));
            assertEquals(document.getNumberOfPages() + 1, imageCount(document));
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String part = stripper.getText(document);
                for (String column : List.of("Nombre", "Casa", "Rol", "Especie", "Descripción breve")) {
                    assertTrue(part.contains(column), "Falta " + column + " en página " + page);
                }
            }
            assertPageNumbers(document);
        }
        assertThrows(IllegalArgumentException.class, () -> REPORTS.listing(List.of(), "", false));
    }

    @Test
    void institutionalWatermarkAppearsInIndividualAndFilteredListing() throws Exception {
        var member = profile("Iñaki Alejandro Žižek Fernández de la Vega", CharacterProfile.House.RAVENCLAW, "Human", null,
                "A finales del invierno de 1981, según el registro provisional de admisión", null, null,
                List.of("Española", "Francesa", "Británica", "Canadiense"),
                new CharacterProfile.Magia("Cierva plateada", List.of("Acebo", "Endrino"), null),
                "/demo/media/Retrato ilustrado.png");
        var photo = ReportPhoto.load(member, true);
        assertFalse(photo.failed());
        assertNotNull(photo.image());
        try (var individual = open(REPORTS.individual(new ReportData.Member(member), photo.image(), true),
                "ficha_individual")) {
            assertEquals(1, individual.getNumberOfPages());
            assertPageNumbers(individual);
            assertA4(individual, false);
            assertEquals(3, imageCount(individual));
            assertWatermarkOnEveryPage(individual);
            var text = new PDFTextStripper().getText(individual);
            for (String expected : List.of("Fernández de la Vega", "registro provisional de admisión", "Canadiense")) {
                assertTrue(text.replaceAll("\\s+", " ").contains(expected), text);
            }
        }

        var query = new CharacterRepository.Query("", CharacterProfile.House.GRYFFINDOR,
                MemberEligibility.Role.STUDENT, 0, 10, List.of());
        var rows = new ReportPreparation(new MockCharacterRepository()).listing(query, ignored -> {});
        assertEquals(10, rows.size());
        try (var listing = open(REPORTS.listing(rows, ReportData.filters(query), true), "listado_filtrado")) {
            assertEquals(2, listing.getNumberOfPages());
            assertA4(listing, true);
            assertWatermarkOnEveryPage(listing);
            var text = new PDFTextStripper().getText(listing);
            assertTrue(text.contains("Casa: Gryffindor") && text.contains("Rol: Estudiante"));
            for (var row : rows) assertTrue(text.contains(row.getName()), row.getName());
        }
    }

    @Test
    void exportNormalizesPathAndPreservesExistingFileWithoutApproval() throws Exception {
        var member = new ReportData.Member(profile("Éloïse / Núñez", null, null, null, null, null, null, List.of(), null, null));
        var pdf = REPORTS.individual(member, null, false);
        assertEquals("ficha_eloise_nunez.pdf", pdf.filename());
        Path destination = temp.resolve("anuario");
        pdf.export(destination, false);
        var pdfFile = ReportPdf.withExtension(destination);
        try (var read = Loader.loadPDF(pdfFile.toFile())) { assertEquals(1, read.getNumberOfPages()); }
        Files.writeString(pdfFile, "Original");
        assertThrows(FileAlreadyExistsException.class, () -> pdf.export(destination, false));
        assertEquals("Original", Files.readString(pdfFile));
        Thread.currentThread().interrupt();
        try { assertThrows(InterruptedException.class, () -> pdf.export(destination, true)); }
        finally { Thread.interrupted(); }
        assertEquals("Original", Files.readString(pdfFile));
        pdf.export(destination, true);
        try (var read = Loader.loadPDF(pdfFile.toFile())) { assertEquals(1, read.getNumberOfPages()); }
        assertThrows(java.io.IOException.class, () -> pdf.export(temp.resolve("no-existe").resolve("anuario.pdf"), false));
        var directory = Files.createDirectory(temp.resolve("directorio.pdf"));
        assertThrows(java.io.IOException.class, () -> pdf.export(directory, true));
        assertTrue(Files.isDirectory(directory));
        try (var files = Files.list(temp)) {
            assertFalse(files.anyMatch(file -> file.getFileName().toString().endsWith(".tmp")));
        }
    }

    private PDDocument open(ReportPdf pdf, String name) throws Exception {
        var file = temp.resolve(name + ".pdf");
        pdf.export(file, false);
        String examples = System.getProperty("anuario.reports.examples");
        if (examples != null) {
            var directory = Files.createDirectories(Path.of(examples));
            Files.copy(file, directory.resolve(file.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            for (int i = 0; i < Math.min(2, pdf.pages()); i++) {
                Files.write(directory.resolve(name + "-" + (i + 1) + ".png"), pdf.previewPage(i));
            }
        }
        return Loader.loadPDF(file.toFile());
    }

    private static void assertA4(PDDocument document, boolean landscape) {
        for (var page : document.getPages()) {
            var box = page.getMediaBox();
            boolean rotated = page.getRotation() % 180 != 0;
            assertEquals(landscape ? 842 : 595, rotated ? box.getHeight() : box.getWidth(), 0.3);
            assertEquals(landscape ? 595 : 842, rotated ? box.getWidth() : box.getHeight(), 0.3);
        }
    }

    private static void assertPageNumbers(PDDocument document) throws Exception {
        var stripper = new PDFTextStripper();
        int total = document.getNumberOfPages();
        for (int page = 1; page <= total; page++) {
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            String footer = "Página " + page + (total > 1 ? "/" + total : "");
            String text = stripper.getText(document).stripTrailing();
            assertTrue(text.endsWith(footer), text);
        }
    }

    private static void assertWatermarkOnEveryPage(PDDocument document) throws Exception {
        var source = javax.imageio.ImageIO.read(ReportPdfTest.class.getResource("/reports/hogwarts-marca-de-agua.png"));
        for (var page : document.getPages()) {
            var images = paintedImages(page);
            assertFalse(images.isEmpty());
            var watermark = images.getFirst();
            assertEquals(source.getWidth(), watermark.getWidth());
            assertEquals(source.getHeight(), watermark.getHeight());
            var mask = watermark.getSoftMask();
            assertNotNull(mask, "El PNG debe conservar su transparencia en el PDF");
            assertEquals(source.getWidth(), mask.getWidth());
            assertEquals(source.getHeight(), mask.getHeight());
        }
    }

    private static int imageCount(PDDocument document) throws Exception {
        int count = 0;
        for (var page : document.getPages()) {
            count += paintedImages(page).size();
        }
        return count;
    }

    private static List<PDImageXObject> paintedImages(PDPage page) throws Exception {
        var images = new ArrayList<PDImageXObject>();
        var tokens = new org.apache.pdfbox.pdfparser.PDFStreamParser(page).parse();
        for (int i = 1; i < tokens.size(); i++) {
            if (tokens.get(i) instanceof org.apache.pdfbox.contentstream.operator.Operator operator
                    && operator.getName().equals("Do") && tokens.get(i - 1) instanceof org.apache.pdfbox.cos.COSName name
                    && page.getResources().getXObject(name) instanceof PDImageXObject image) images.add(image);
        }
        return images;
    }

    private static CharacterProfile profile(String name, CharacterProfile.House house, String species,
                                            String description, String birth, String nationality, LocalDate date,
                                            List<String> nationalities, CharacterProfile.Magia magic, String photo) {
        return new CharacterProfile(UUID.randomUUID(), name, house, "Estudiante", description, birth,
                nationality, species, null, magic, photo, null, null, List.of(), date, nationalities);
    }
}
