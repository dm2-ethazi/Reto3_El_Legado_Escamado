package es.legadoescamado.anuario.characters;

import java.util.List;

import static es.legadoescamado.anuario.characters.CharacterProfile.House;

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
        if (cleaned.isEmpty() || cleaned.codePointCount(0, cleaned.length()) > 160) {
            throw new IllegalArgumentException("Introduce un nombre de entre 1 y 160 caracteres.");
        }
        return cleaned;
    }

    static boolean isEligibleProfile(CharacterProfile profile) {
        return isEligible(profile.nombre(), profile.casa(), Role.fromLabel(profile.rol()));
    }

    public enum Role {
        STUDENT("Estudiante"), TEACHER("Profesor"), HEAD("Director"), DEPUTY("Subdirector");

        private final String label;

        Role(String label) { this.label = label; }

        public static Role fromLabel(String label) {
            for (Role role : values()) if (role.label.equalsIgnoreCase(label)) return role;
            return null;
        }

        @Override public String toString() { return label; }
    }
}
