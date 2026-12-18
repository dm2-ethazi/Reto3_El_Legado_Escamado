package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocationLinksTest {
    @Test
    void opensAnExactPinAndSendsOnlyCoordinates() {
        var place = new Ubicacion(new BigDecimal("51.4997"), new BigDecimal("-0.1254"), "<script>Nombre privado</script>",
                "2026-12-15T00:00:00Z", "local");
        var pin = LocationLinks.googleMaps(place).orElseThrow();
        assertEquals("https://www.google.com/maps/search/?api=1&query=51.499700%2C-0.125400", pin.toASCIIString());
        assertEquals("https://www.google.com/maps/@?api=1&map_action=map&center=51.499700%2C-0.125400&basemap=satellite&zoom=15",
                LocationLinks.googleSatellite(place).orElseThrow().toASCIIString());
        assertEquals("https://maps.example.org/dein/google-maps.html#coordinates=51.499700%2C-0.125400",
                LocationLinks.googleEmbedPage(place, "https://maps.example.org/dein/google-maps.html").orElseThrow().toASCIIString());
    }

    @Test
    void handlesGeographicLimitsAndMissingLocation() {
        var place = new Ubicacion(BigDecimal.valueOf(-90), BigDecimal.valueOf(180), "Límite");
        assertEquals("api=1&query=-90.000000%2C180.000000", LocationLinks.googleMaps(place).orElseThrow().getRawQuery());
        assertTrue(LocationLinks.googleMaps(null).isEmpty());
        assertTrue(LocationLinks.googleSatellite(null).isEmpty());
        assertTrue(LocationLinks.googleEmbedPage(null, "https://maps.example.org/").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new Ubicacion(BigDecimal.valueOf(91), BigDecimal.ZERO, "Fuera"));
    }

    @Test
    void optionalViewRequiresAnHttpsPageWithoutCredentialsOrParameters() {
        var place = new Ubicacion(BigDecimal.ZERO, BigDecimal.ZERO, "Origen");
        assertTrue(LocationLinks.googleEmbedPage(place, null).isEmpty());
        for (String invalid : new String[]{"", "http://maps.example.org/", "file:///mapa.html", "javascript:alert(1)",
                "https://usuario@maps.example.org/", "https://maps.example.org/?clave=ejemplo",
                "https://maps.example.org/#otro", "https://maps.example.org:99999/", "https://mapa inválido/"}) {
            assertTrue(LocationLinks.googleEmbedPage(place, invalid).isEmpty(), invalid);
        }
        assertEquals("https://maps.example.org:8443/mapa#coordinates=0.000000%2C0.000000",
                LocationLinks.googleEmbedPage(place, " https://maps.example.org:8443/mapa ").orElseThrow().toASCIIString());
    }
}
