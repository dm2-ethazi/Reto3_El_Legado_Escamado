package es.legadoescamado.anuario.config;

import static es.legadoescamado.anuario.config.Texts.tr;

import java.net.URI;
import java.time.Duration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Valida la dirección base del servicio, guarda la preferencia local y construye la URL de comprobación. */
public record ApiConfiguration(URI baseUrl) {
    public static final Duration TIMEOUT = Duration.ofSeconds(4);
    public static final String DEFAULT_URL = "https://uncivil-kindred-clock.ngrok-free.dev/";

    public static Path settingsFile() {
        return Path.of(System.getProperty("anuario.api.settings", "datos-locales/api-url.txt"));
    }

    public static String readUrl(Path file, String fallback) throws IOException {
        if (Files.notExists(file)) return fallback;
        return parse(Files.readString(file)).baseUrl().toString();
    }

    public void save(Path file) throws IOException {
        Path destination = file.toAbsolutePath();
        Path directory = Files.createDirectories(destination.getParent());
        Path temp = Files.createTempFile(directory, "api-url-", ".tmp");
        try {
            Files.writeString(temp, baseUrl.toString());
            try {
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public ApiConfiguration {
        String scheme = baseUrl.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || baseUrl.getHost() == null || baseUrl.getUserInfo() != null
                || baseUrl.getQuery() != null || baseUrl.getFragment() != null
                || baseUrl.getPort() == 0 || baseUrl.getPort() > 65535) {
            throw new IllegalArgumentException(tr("baseUrl"));
        }
        String normalized = baseUrl.normalize().toString().replaceFirst("/+$", "");
        if (normalized.endsWith("/api/v1") && baseUrl.getRawPath().length() >= 7) {
            normalized = normalized.substring(0, normalized.length() - 7);
        }
        baseUrl = URI.create(normalized + "/");
    }

    public static String configuredUrl() {
        String property = System.getProperty("anuario.api.base-url");
        if (property != null && !property.isBlank()) {
            return property;
        }
        String environment = System.getenv("ANUARIO_API_BASE_URL");
        return environment == null || environment.isBlank() ? DEFAULT_URL : environment;
    }

    public static ApiConfiguration parse(String value) {
        try {
            return new ApiConfiguration(URI.create(value.strip()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(tr("baseUrl"),
                    exception);
        }
    }

    public URI healthUri() {
        return baseUrl.resolve("api/v1/health");
    }
}
