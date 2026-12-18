package es.legadoescamado.anuario.characters;

import static es.legadoescamado.anuario.config.Texts.tr;

import java.util.List;

import static es.legadoescamado.anuario.characters.CharacterProfile.House;

/** Determina quién puede aparecer en la comunidad educativa según el nombre, la casa y el cargo. */
public final class MemberEligibility {
    private static final List<House> HOUSES = List.of(House.GRYFFINDOR, House.SLYTHERIN, House.RAVENCLAW, House.HUFFLEPUFF);

    private MemberEligibility() {}

    public static List<House> houses() {
        return HOUSES;
    }

    public static boolean isEligible(String name, House house, Role role) {
        return name != null && !name.isBlank() && house != null && HOUSES.contains(house) && role != null;
    }

    public static String checkedName(String value) {
        String cleaned = value == null ? "" : value.strip();
        // Cuenta los puntos de código para que un carácter suplementario no ocupe dos posiciones del límite.
        if (cleaned.isEmpty() || cleaned.codePointCount(0, cleaned.length()) > 160) {
            throw new IllegalArgumentException(tr("memberName"));
        }
        return cleaned;
    }

    public static boolean isEligibleProfile(CharacterProfile profile) {
        return isEligible(profile.nombre(), profile.casa(), Role.fromLabel(profile.rol()));
    }

    public enum Role {
        STUDENT("Estudiante"), TEACHER("Profesor"), HEAD("Director"), DEPUTY("Subdirector");

        private final String label;

        Role(String label) { this.label = label; }

        public String displayLabel() {
            return es.legadoescamado.anuario.config.Texts.tr("role." + name());
        }

        public static Role fromDisplayLabel(String text) {
            for (Role role : values()) if (role.displayLabel().equals(text)) return role;
            return null;
        }

        public static Role fromLabel(String label) {
            for (Role role : values()) if (role.label.equalsIgnoreCase(label)) return role;
            return null;
        }

        @Override public String toString() { return label; }
    }
}
