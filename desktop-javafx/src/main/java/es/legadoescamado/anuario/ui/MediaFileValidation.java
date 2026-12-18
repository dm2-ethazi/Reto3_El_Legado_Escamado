package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.MediaRepository;
import es.legadoescamado.anuario.characters.MediaRepository.Kind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Aplica las mismas comprobaciones locales al añadir archivos y al sustituirlos antes de la subida. */
final class MediaFileValidation {
    record Problem(String title, String message) {}
    private MediaFileValidation() {}

    static Optional<Problem> check(Kind kind, List<Path> paths) {
        for (Path path : paths) {
            String name = path.getFileName().toString();
            try {
                if (!Files.isRegularFile(path)) return Optional.of(new Problem(tr("archivo_no_valido"),
                        tr("no_se_puede_utilizar") + name + tr("selecciona_un_archivo_valido")));
                long bytes = Files.size(path);
                if (bytes > MediaRepository.maximumBytes(kind)) {
                    String type = kind == Kind.VIDEO ? tr("el_video") : tr("la_imagen");
                    String size = String.format(Locale.forLanguageTag("es-ES"), "%,.2f MiB (%,d bytes)",
                            bytes / 1048576d, bytes);
                    return Optional.of(new Problem(tr("archivo_demasiado_grande"), type + " «" + name
                            + tr("supera_el_tamano_maximo_de") + MediaRepository.sizeHint(kind)
                            + tr("tamano_del_archivo") + size + tr("no_se_ha_enviado_ningun_archivo_de")));
                }
                if (bytes <= 0) return Optional.of(new Problem(tr("archivo_vacio"),
                        "«" + name + tr("esta_vacio_selecciona_otro_archivo")));
            } catch (IOException | SecurityException error) {
                return Optional.of(new Problem(tr("archivo_no_disponible"), tr("no_se_pudo_leer") + name + "»."));
            }
        }
        return Optional.empty();
    }
}
