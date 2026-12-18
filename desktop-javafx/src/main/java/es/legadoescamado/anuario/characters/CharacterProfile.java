package es.legadoescamado.anuario.characters;

import static es.legadoescamado.anuario.config.Texts.tr;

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
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Ficha inmutable del personaje. Los métodos with… crean una copia que conserva los datos ajenos a la edición. */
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

    record RemoteVersion(java.net.URI base, String etag, String photoReference, Integer version,
                         MagicRead magicRead, BigInteger magicRevision) {}

    public enum MagicRead { OMITTED, ABSENT, PARTIAL, COMPLETE }

    public MagicRead magicRead() {
        if (remoteVersion != null) return remoteVersion.magicRead();
        return magia == null ? MagicRead.ABSENT : MagicRead.COMPLETE;
    }

    public BigInteger magicRevision() {
        return remoteVersion == null ? null : remoteVersion.magicRevision();
    }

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

    /** Actualiza los datos personales que quedan fuera del editor básico de miembros. */
    public CharacterProfile withPersonalDetails(String gender, List<String> aliases) {
        if (!java.util.Objects.equals(genero, gender) && gender != null) {
            gender = gender.strip();
            if (gender.isEmpty()) gender = null;
            else if (gender.codePointCount(0, gender.length()) > 40)
                throw new IllegalArgumentException("El género no puede superar 40 caracteres.");
        }
        if (!alias.equals(aliases)) {
            var clean = new ArrayList<String>();
            var seen = new java.util.HashSet<String>();
            for (String value : aliases) {
                String item = value.strip();
                if (item.isEmpty()) throw new IllegalArgumentException("Los alias no pueden estar vacíos.");
                if (item.codePointCount(0, item.length()) > 160)
                    throw new IllegalArgumentException("Cada alias puede tener hasta 160 caracteres.");
                if (!seen.add(SearchText.normalize(item)))
                    throw new IllegalArgumentException("No repitas alias.");
                clean.add(item);
            }
            aliases = clean;
        }
        return new CharacterProfile(id, nombre, casa, rol, descripcion, nacimiento, nacionalidad,
                especie, gender, magia, fotografia, ubicacionMuggle, multimedia, aliases,
                nacimientoConfirmado, nacionalidadesConfirmadas, remoteVersion);
    }

    /** Conserva el resto de la ficha al cambiar la descripción. */
    public CharacterProfile withDescription(String description) {
        if (!java.util.Objects.equals(descripcion, description) && description != null) {
            description = description.strip();
            if (description.isEmpty()) description = null;
        }
        return new CharacterProfile(id, nombre, casa, rol, description, nacimiento, nacionalidad,
                especie, genero, magia, fotografia, ubicacionMuggle, multimedia, alias,
                nacimientoConfirmado, nacionalidadesConfirmadas, remoteVersion);
    }

    CharacterProfile withMagic(Magia magic) {
        return new CharacterProfile(id, nombre, casa, rol, descripcion, nacimiento, nacionalidad,
                especie, genero, magic, fotografia, ubicacionMuggle, multimedia, alias,
                nacimientoConfirmado, nacionalidadesConfirmadas);
    }

    CharacterProfile withLocation(Ubicacion location) {
        return new CharacterProfile(id, nombre, casa, rol, descripcion, nacimiento, nacionalidad,
                especie, genero, magia, fotografia, location, multimedia, alias,
                nacimientoConfirmado, nacionalidadesConfirmadas);
    }

    CharacterProfile withMedia(String photo, JsonNode media) {
        return new CharacterProfile(id, nombre, casa, rol, descripcion, nacimiento, nacionalidad,
                especie, genero, magia, photo, ubicacionMuggle, media, alias,
                nacimientoConfirmado, nacionalidadesConfirmadas);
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

    public record Magia(String patronus, List<String> varitas, String historia, @JsonIgnore BigInteger revision) {
        public Magia(String patronus, List<String> varitas, String historia) {
            this(patronus, varitas, historia, null);
        }
        public Magia {
            patronus = optional(patronus);
            historia = optional(historia);
            varitas = varitas == null ? List.of() : varitas.stream()
                    .filter(value -> value != null && !value.isBlank()).toList();
        }

        public boolean empty() {
            return patronus == null && varitas.isEmpty() && historia == null;
        }

        public Magia withPatronus(String value) {
            return new Magia(required(value, tr("patronusRequired")), varitas, historia);
        }

        public Magia withHistory(String value) {
            required(value, tr("historyRequired"));
            return new Magia(patronus, varitas, value);
        }

        public Magia withWand(int index, String value) {
            String description = required(value, tr("wandRequired"));
            var wands = new ArrayList<>(varitas);
            if (index == wands.size()) wands.add(description);
            else wands.set(index, description);
            validateWands(wands, index);
            return new Magia(patronus, wands, historia);
        }

        public Magia withoutWand(int index) {
            var wands = new ArrayList<>(varitas);
            wands.remove(index);
            return new Magia(patronus, wands, historia);
        }

        void validateChangesFrom(Magia original) {
            var oldCounts = new HashMap<String, Integer>();
            for (String value : original.varitas) oldCounts.merge(wandKey(value), 1, Integer::sum);
            var newCounts = new HashMap<String, Integer>();
            for (String value : varitas) {
                String key = wandKey(value);
                int count = newCounts.merge(key, 1, Integer::sum);
                if (count > Math.max(1, oldCounts.getOrDefault(key, 0))) throw duplicateWand();
            }
        }

        private static void validateWands(List<String> wands, int edited) {
            String description = wandKey(wands.get(edited));
            for (int index = 0; index < wands.size(); index++) {
                if (index != edited && description.equals(wandKey(wands.get(index)))) {
                    throw duplicateWand();
                }
            }
        }

        private static IllegalArgumentException duplicateWand() {
            return new IllegalArgumentException(tr("wandDuplicate"));
        }

        private static String wandKey(String value) {
            return SearchText.normalize(value.strip().replaceAll("(?U)\\s+", " "));
        }

        private static String optional(String value) {
            return value == null || value.isBlank() ? null : value;
        }

        private static String required(String value, String message) {
            if (optional(value) == null) throw new IllegalArgumentException(message);
            return value.strip();
        }
    }

    public record Ubicacion(BigDecimal latitud, BigDecimal longitud,
                            @JsonProperty("nombre_lugar") @JsonAlias("nombre") String nombre,
                            @JsonProperty("actualizada_en") String updatedAt, String origen) {
        public Ubicacion(BigDecimal latitud, BigDecimal longitud, String nombre) {
            this(latitud, longitud, nombre, null, null);
        }
        public Ubicacion {
            nombre = placeName(nombre);
            latitud = validateCoordinate(latitud, 90);
            longitud = validateCoordinate(longitud, 180);
        }

        public static String placeName(String value) {
            String name = value == null ? "" : value.strip();
            if (name.isEmpty() || name.codePointCount(0, name.length()) > 100) {
                throw new IllegalArgumentException(tr("placeName"));
            }
            return name;
        }

        public static BigDecimal coordinate(String input, int limit) {
            String text = input == null ? "" : input.strip();
            if (!text.matches("[+-]?[0-9]+(?:[.,][0-9]{1,6})?")) {
                throw new IllegalArgumentException(tr("decimal"));
            }
            return validateCoordinate(new BigDecimal(text.replace(',', '.')), limit);
        }

        private static BigDecimal validateCoordinate(BigDecimal value, int limit) {
            if (value == null || value.abs().compareTo(BigDecimal.valueOf(limit)) > 0) {
                throw new IllegalArgumentException(tr("coordinate").formatted(limit,limit));
            }
            if (value.stripTrailingZeros().scale() > 6) {
                throw new IllegalArgumentException(tr("precision"));
            }
            return value.setScale(6);
        }

        public String coordinates() { return latitud.toPlainString() + ", " + longitud.toPlainString(); }
    }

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
