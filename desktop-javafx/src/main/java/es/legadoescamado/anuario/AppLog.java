package es.legadoescamado.anuario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletionStage;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

/** Registro privado. Solo admite descripciones técnicas, nunca texto de formularios o respuestas. */
public final class AppLog {
    private static final Logger LOG = Logger.getAnonymousLogger();
    private static final int LIMIT = 5 * 1024 * 1024;
    private static final int FILES = 5;
    private static volatile DiskHandler disk;

    private AppLog() {}

    public static synchronized void start() {
        if (disk != null) return;
        try {
            LOG.setUseParentHandlers(false);
            LOG.setLevel(Level.ALL);
            var source = Path.of(AppLog.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            var directory = Files.isDirectory(source) ? projectDirectory(source) : source.getParent();
            disk = new DiskHandler(directory.resolve("logs"));
            LOG.addHandler(disk);
            info("JavaFX", "Inicio de la aplicación");
        } catch (Exception unavailable) {
            System.err.println("Registro local no disponible.");
        }
    }

    private static Path projectDirectory(Path classes) {
        for (Path dir = classes; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("pom.xml"))) return dir;
        }
        return classes;
    }

    public static synchronized void stop() {
        if (disk == null) return;
        info("JavaFX", "Cierre de la aplicación");
        LOG.removeHandler(disk);
        disk = null;
    }

    public static void info(String component, String event) {
        event(Level.INFO, component, event, null);
    }

    public static void event(Level level, String component, String event, Throwable failure) {
        if (disk == null) return;
        try {
            // Evitar mensajes y trazas con URLs, rutas locales o fragmentos del cuerpo HTTP.
            if (failure != null) {
                var cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                        ? failure.getCause() : failure;
                event += " [" + cause.getClass().getSimpleName() + "]";
            }
            LOG.logp(level, component, "", event);
        } catch (RuntimeException ignored) {
            // Un fallo de diagnóstico no cambia el resultado de la operación.
        }
    }

    /** Observa sin sustituir el futuro original ni alterar la propagación de cancelaciones. */
    public static <T extends CompletionStage<?>> T observe(String component, String operation, T task) {
        task.whenComplete((value, error) -> {
            if (error == null) info(component, operation + " completada");
            else event(Level.SEVERE, component, operation + " fallida", error);
        });
        return task;
    }

    private static final class DiskHandler extends Handler {
        private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSSXXX")
                .withZone(java.time.ZoneId.systemDefault());
        private final Path directory;
        private boolean warned;

        DiskHandler(Path directory) { this.directory = directory; }

        private Path file(int index) {
            return directory.resolve(index == 0 ? "anuario.log" : "anuario.log." + index);
        }

        @Override public synchronized void publish(LogRecord record) {
            try {
                Level severity = record.getLevel();
                String level = severity == Level.SEVERE ? "ERROR" : severity == Level.WARNING ? "WARN"
                        : severity == Level.INFO ? "INFO" : "DEBUG";
                String line = TIME.format(record.getInstant()) + " " + level + " [" + record.getSourceClassName()
                        + "] " + record.getMessage().replace('\r', ' ').replace('\n', ' ') + System.lineSeparator();
                byte[] bytes = line.getBytes(UTF_8);
                if (bytes.length > LIMIT) return;
                Files.createDirectories(directory);
                Path active = file(0);
                if (Files.exists(active) && Files.size(active) + bytes.length > LIMIT) {
                    for (int i = FILES - 1; i > 0; i--) {
                        Path previous = file(i - 1);
                        if (Files.exists(previous)) Files.move(previous, file(i), REPLACE_EXISTING);
                    }
                }
                Files.write(active, bytes, CREATE, APPEND);
                warned = false;
            } catch (IOException | RuntimeException unavailable) {
                if (!warned) System.err.println("No se pudo escribir el registro local.");
                warned = true;
            }
        }

        // Cada escritura cierra el archivo antes de volver, también en Windows.
        @Override public void flush() {}
        @Override public void close() {}
    }
}
