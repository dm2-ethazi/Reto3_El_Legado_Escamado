package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

public record CharacterProfile(UUID id, String nombre, House casa, String rol, String descripcion,
                               String nacimiento, String nacionalidad, String especie, String genero,
                               Magia magia, @JsonProperty("imagen_url") String fotografia,
                               @JsonProperty("ubicacion_muggle") Ubicacion ubicacionMuggle,
                               JsonNode multimedia, List<String> alias,
                               @JsonProperty("nacimiento_confirmado")
                               @JsonSerialize(using = ToStringSerializer.class)
                               @JsonDeserialize(using = IsoDate.class) LocalDate nacimientoConfirmado,
                               @JsonProperty("nacionalidades_confirmadas") List<String> nacionalidadesConfirmadas,
                               @JsonIgnore RemoteVersion remoteVersion) {
    public CharacterProfile(UUID id, String nombre, House casa, String rol, String descripcion,
                            String nacimiento, String nacionalidad, String especie, String genero,
                            Magia magia, String fotografia, Ubicacion ubicacionMuggle, JsonNode multimedia,
                            List<String> alias, LocalDate nacimientoConfirmado, List<String> nacionalidadesConfirmadas) {
        this(id, nombre, casa, rol, descripcion, nacimiento, nacionalidad, especie, genero, magia,
                fotografia, ubicacionMuggle, multimedia, alias, nacimientoConfirmado, nacionalidadesConfirmadas, null);
    }

    record RemoteVersion(java.net.URI base, String etag) {}

    public CharacterProfile {
        alias = alias == null ? List.of() : List.copyOf(alias);
        nacionalidadesConfirmadas = nacionalidadesConfirmadas == null ? List.of()
                : nacionalidadesConfirmadas.stream().map(String::strip).filter(value -> !value.isEmpty())
                        .distinct().toList();
        if (id == null || nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("El personaje requiere UUID y nombre");
        }
    }

    public CharacterProfile withStudentDetails(String name, House house, LocalDate birthDate,
                                                List<String> nationalities) {
        return withMemberDetails(name, house, rol, birthDate, nationalities);
    }

    public CharacterProfile withMemberDetails(String name, House house, String role, LocalDate birthDate,
                                               List<String> nationalities) {
        return withMemberDetails(name, house, role, birthDate, nationalities, especie);
    }

    public CharacterProfile withMemberDetails(String name, House house, String role, LocalDate birthDate,
                                               List<String> nationalities, String species) {
        return new CharacterProfile(id, name, house, role, descripcion, nacimiento, nacionalidad,
                species, genero, magia, fotografia, ubicacionMuggle, multimedia, alias, birthDate, nationalities);
    }

    static final class IsoDate extends JsonDeserializer<LocalDate> {
        @Override
        public LocalDate deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            String text = parser.getText();
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException failure) {
                return (LocalDate) context.handleWeirdStringValue(LocalDate.class, text, "Se esperaba una fecha ISO");
            }
        }
    }

    public House house() {
        return casa == null ? House.NONE : casa;
    }

    public record Magia(String patronus, List<String> varitas, String historia) {
        public Magia {
            patronus = optional(patronus);
            historia = optional(historia);
            varitas = varitas == null ? List.of() : varitas.stream()
                    .filter(value -> value != null && !value.isBlank()).toList();
        }

        private static String optional(String value) {
            return value == null || value.isBlank() ? null : value;
        }

    }

    public record Ubicacion(BigDecimal latitud, BigDecimal longitud,
                            @JsonProperty("nombre_lugar") @JsonAlias("nombre") String nombre) {}

    public enum House {
        GRYFFINDOR("Gryffindor"), SLYTHERIN("Slytherin"), RAVENCLAW("Ravenclaw"),
        HUFFLEPUFF("Hufflepuff"), NONE("Sin casa");

        private final String label;

        House(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
