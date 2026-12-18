package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** Lee los catálogos incluidos en los recursos de la aplicación. */
final class CatalogResources {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CatalogResources() {}

    static <T> List<T> load(String resource, TypeReference<List<T>> type) {
        try (var stream = CatalogResources.class.getResourceAsStream("/catalogos/" + resource)) {
            if (stream == null) throw new IOException("Falta el recurso " + resource);
            return List.copyOf(MAPPER.readValue(stream, type));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
