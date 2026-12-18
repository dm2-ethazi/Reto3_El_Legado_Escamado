package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class LocationRepositoryTest {
    @Test
    void validatesPrecisionRangesAndLegacyJson() throws Exception {
        assertEquals(new BigDecimal("51.530800"), Ubicacion.coordinate("51,530800", 90));
        assertEquals(new BigDecimal("-0.123800"), Ubicacion.coordinate("-0.1238", 180));
        assertEquals(new BigDecimal("90.000000"), Ubicacion.coordinate("90", 90));
        assertEquals(new BigDecimal("-90.000000"), Ubicacion.coordinate("-90", 90));
        assertEquals(new BigDecimal("180.000000"), Ubicacion.coordinate("180", 180));
        assertEquals(new BigDecimal("-180.000000"), Ubicacion.coordinate("-180", 180));
        for (String invalid : new String[]{"", "91", "-90.000001", "NaN", "Infinity", "1e2", "1.234,56", "0.0000001"}) {
            assertThrows(IllegalArgumentException.class, () -> Ubicacion.coordinate(invalid, 90));
        }
        assertThrows(IllegalArgumentException.class, () -> Ubicacion.coordinate("180.000001", 180));
        assertThrows(IllegalArgumentException.class, () -> Ubicacion.placeName(" "));
        assertThrows(IllegalArgumentException.class, () -> Ubicacion.placeName("á".repeat(101)));
        var mapper = new ObjectMapper();
        var decoded = mapper.readValue("""
                {"latitud":0,"longitud":0,"nombre":"Lugar de prueba"}
                """, Ubicacion.class);
        assertEquals("0.000000, 0.000000", decoded.coordinates());
        var encoded = mapper.readTree(mapper.writeValueAsString(decoded));
        assertTrue(encoded.get("latitud").isNumber());
        assertEquals("Lugar de prueba", encoded.get("nombre_lugar").textValue());
    }

    @Test
    void persistsCreatesEditsAndDeletesByUuidWithoutChangingOtherData() throws Exception {
        var dir = Files.createTempDirectory("anuario-location-");
        var store = dir.resolve("members.json");
        try {
            var id = UUID.fromString("a1300000-0000-4000-8000-000000000003");
            var repo = new MockCharacterRepository(store);
            var original = repo.findById(id).toCompletableFuture().join().orElseThrow();
            assertTrue(repo.findLocation(id).toCompletableFuture().join().isEmpty());
            var one = new Ubicacion(BigDecimal.ZERO, BigDecimal.ZERO, "Origen");
            var two = new Ubicacion(BigDecimal.valueOf(90), BigDecimal.valueOf(-180), "Extremo");
            assertEquals(one, repo.saveLocation(id, null, one).toCompletableFuture().join());
            assertThrows(CompletionException.class, () -> repo.saveLocation(id, null, two).toCompletableFuture().join());
            repo.saveLocation(id, one, two).toCompletableFuture().join();
            repo.update(original, original.withMemberDetails(original.nombre(), original.casa(), original.rol(),
                    null, original.nacionalidadesConfirmadas())).toCompletableFuture().join();
            var restarted = new MockCharacterRepository(store);
            assertEquals(two, restarted.findLocation(id).toCompletableFuture().join().orElseThrow());
            assertThrows(CompletionException.class, () -> restarted.deleteLocation(id, one).toCompletableFuture().join());
            restarted.deleteLocation(id, two).toCompletableFuture().join();
            assertEquals(original, restarted.findById(id).toCompletableFuture().join().orElseThrow());
            assertTrue(new MockCharacterRepository(store).findLocation(id).toCompletableFuture().join().isEmpty());
            assertThrows(CompletionException.class, () -> restarted.findLocation(new UUID(0, 0)).toCompletableFuture().join());
        } finally {
            Files.deleteIfExists(store);
            Files.deleteIfExists(dir);
        }
    }
}
