package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Construye enlaces de Google Maps a partir de las coordenadas de la ficha. */
final class LocationLinks {
    private LocationLinks() {}

    static Optional<URI> googleMaps(Ubicacion place) {
        return coordinates(place).map(pair -> URI.create("https://www.google.com/maps/search/?api=1&query=" + pair));
    }

    static Optional<URI> googleSatellite(Ubicacion place) {
        return coordinates(place).map(pair -> URI.create("https://www.google.com/maps/@?api=1&map_action=map&center="
                + pair + "&basemap=satellite&zoom=15"));
    }

    static Optional<URI> googleEmbedPage(Ubicacion place, String configuredPage) {
        if (configuredPage == null || configuredPage.isBlank()) return Optional.empty();
        URI page;
        try {
            page = URI.create(configuredPage.strip());
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
        if (!"https".equalsIgnoreCase(page.getScheme()) || page.getHost() == null
                || page.getRawUserInfo() != null || page.getRawQuery() != null || page.getRawFragment() != null
                || page.getPort() == 0 || page.getPort() > 65535) return Optional.empty();
        // El navegador omite el fragmento de la URL en la petición al servidor.
        return coordinates(place).map(pair -> URI.create(page.toASCIIString() + "#coordinates=" + pair));
    }

    private static Optional<String> coordinates(Ubicacion place) {
        // El constructor de Ubicacion comprueba los límites geográficos y normaliza los decimales.
        if (place == null) return Optional.empty();
        return Optional.of(URLEncoder.encode(place.latitud().toPlainString() + "," + place.longitud().toPlainString(),
                StandardCharsets.UTF_8));
    }
}
