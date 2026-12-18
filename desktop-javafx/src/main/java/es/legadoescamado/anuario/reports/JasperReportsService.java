package es.legadoescamado.anuario.reports;

import es.legadoescamado.anuario.AppLog;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.SimpleJasperReportsContext;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import net.sf.jasperreports.pdf.JRPdfExporter;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.pdf.SimplePdfExporterConfiguration;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Prepara las plantillas y los parámetros de JasperReports para generar fichas individuales y listados. */
public final class JasperReportsService {
    private static final String FICHA = "ficha_individual";
    private static final String LISTADO = "listado_personajes";
    private static final float WATERMARK_ALPHA_FACTOR = 0.25f;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu · HH:mm");
    private final Map<String, JasperReport> templates = new HashMap<>();

    public ReportPdf individual(ReportData.Member member, BufferedImage image, boolean demo)
            throws IOException, JRException, InterruptedException {
        var parameters = common(demo);
        parameters.put("PHOTO", image);
        return render(FICHA, List.of(member), parameters, filename(member.getName()));
    }

    public ReportPdf listing(List<ReportData.Member> members, String filters, boolean demo)
            throws IOException, JRException, InterruptedException {
        if (members.isEmpty()) throw new IllegalArgumentException("El listado requiere al menos un personaje.");
        var parameters = common(demo);
        parameters.put("FILTERS", filters);
        parameters.put("TOTAL", members.size());
        return render(LISTADO, members, parameters, "listado_personajes.pdf");
    }

    private static Map<String, Object> common(boolean demo) throws IOException {
        var parameters = new HashMap<String, Object>();
        parameters.put("DATE", DATE.format(ZonedDateTime.now()));
        parameters.put("DEMO", demo);
        parameters.put("LOGO", JasperReportsService.class.getResource("/images/logos/logo-sin-nombre.png"));
        parameters.put("WATERMARK", mutedWatermark());
        parameters.put("REPORT_LOCALE", Locale.forLanguageTag("es-ES"));
        return parameters;
    }

    private static BufferedImage mutedWatermark() throws IOException {
        var source = ImageIO.read(JasperReportsService.class.getResource("/reports/hogwarts-marca-de-agua.png"));
        var watermark = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        var graphics = watermark.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.SrcOver.derive(WATERMARK_ALPHA_FACTOR));
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return watermark;
    }

    private ReportPdf render(String type, List<ReportData.Member> rows, Map<String, Object> parameters,
                             String filename) throws JRException, IOException, InterruptedException {
        ReportPreparation.checkCancelled();
        var template = template(type);
        ReportPreparation.checkCancelled();
        var print = JasperFillManager.fillReport(template, parameters, new JRBeanCollectionDataSource(rows));
        ReportPreparation.checkCancelled();
        var bytes = new ByteArrayOutputStream();
        var exporter = new JRPdfExporter();
        var metadata = new SimplePdfExporterConfiguration();
        metadata.setMetadataTitle(template.getName().equals(FICHA) ? "Ficha individual del personaje" : "Listado de personajes");
        metadata.setMetadataAuthor("El Legado Escamado");
        exporter.setConfiguration(metadata);
        exporter.setExporterInput(new SimpleExporterInput(print));
        exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(bytes));
        exporter.exportReport();
        ReportPreparation.checkCancelled();
        AppLog.info("JasperReportsService", "Informe PDF generado");
        return new ReportPdf(bytes.toByteArray(), filename, print.getPages().size());
    }

    private synchronized JasperReport template(String type) throws IOException, JRException {
        var cached = templates.get(type);
        if (cached != null) return cached;
        try (var source = getClass().getResourceAsStream("/reports/" + type + ".jrxml")) {
            if (source == null) throw new IOException("Plantilla de informe no encontrada: " + type);
            var context = new SimpleJasperReportsContext();
            context.setProperty("net.sf.jasperreports.compiler.java", "net.sf.jasperreports.jdt.JRJdtCompiler");
            var compiled = JasperCompileManager.getInstance(context).compile(source);
            templates.put(type, compiled);
            return compiled;
        } catch (IOException | JRException failure) {
            throw new TemplateFailure(failure);
        }
    }

    public static final class TemplateFailure extends JRException {
        TemplateFailure(Throwable cause) { super("No se pudo preparar la plantilla del informe.", cause); }
    }

    static String filename(String name) {
        String slug = Normalizer.normalize(name, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
        if (slug.isEmpty()) slug = "personaje";
        return "ficha_" + slug.substring(0, Math.min(90, slug.length())) + ".pdf";
    }
}
