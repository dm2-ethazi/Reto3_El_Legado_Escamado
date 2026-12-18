package es.legadoescamado.anuario.reports;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** Utiliza los mismos bytes del PDF para mostrar la vista previa y guardar el archivo. */
public final class ReportPdf {
    private final byte[] bytes;
    private final String filename;
    private final int pages;

    ReportPdf(byte[] bytes, String filename, int expectedPages) throws IOException {
        this.bytes = bytes;
        this.filename = filename;
        try (var document = Loader.loadPDF(bytes)) {
            pages = document.getNumberOfPages();
            if (pages == 0 || pages != expectedPages) throw new IOException("El PDF generado no contiene todas las páginas.");
        }
    }

    public String filename() { return filename; }
    public int pages() { return pages; }

    public byte[] previewPage(int page) throws IOException {
        try (var document = Loader.loadPDF(bytes); var output = new ByteArrayOutputStream()) {
            var image = new PDFRenderer(document).renderImageWithDPI(page, 144);
            if (!ImageIO.write(image, "png", output)) throw new IOException("No se pudo mostrar la página del PDF.");
            return output.toByteArray();
        }
    }

    public static Path withExtension(Path file) {
        String name = file.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? file : file.resolveSibling(name + ".pdf");
    }

    public void export(Path destination, boolean replace) throws IOException, InterruptedException {
        ReportPreparation.checkCancelled();
        Path target = withExtension(destination).toAbsolutePath();
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("El destino del PDF es un directorio.");
        }
        Path temporary = Files.createTempFile(target.getParent(), ".anuario-", ".tmp");
        try {
            Files.write(temporary, bytes);
            if (Files.size(temporary) != bytes.length) throw new IOException("El archivo PDF quedó incompleto.");
            ReportPreparation.checkCancelled();
            if (replace) {
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
