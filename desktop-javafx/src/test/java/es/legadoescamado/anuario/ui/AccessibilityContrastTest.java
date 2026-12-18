package es.legadoescamado.anuario.ui;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AccessibilityContrastTest {
    @Test void contrastReferenceValues() {
        assertEquals(21.0, AccessibilitySupport.contrast(0, 0xffffff), 0.00001);
        assertEquals(1.0, AccessibilitySupport.contrast(0xE8B64D, 0xE8B64D), 0.00001);
    }
    @Test void textPairsMeetAa() {
        check(0x31261f, 0xf7efe4, 4.5);
        check(0xf7efe4, 0x5a4438, 4.5);
        check(0x31261f, 0xe8b64d, 4.5);
        check(0x5a4438, 0xf7efe4, 4.5);
        check(0xffffff, 0xa24f41, 4.5);
        check(0xf7efe4, 0x211b17, 4.5);
        check(0xc9b8a8, 0x211b17, 4.5);
    }
    @Test void controlBoundariesAndFocusMeetAa() {
        check(0x705a48, 0xf7efe4, 3);
        check(0x705a48, 0xffffff, 3);
        check(0x705a48, 0xd4b58e, 3);
        check(0x28526c, 0xf7efe4, 3);
        check(0x28526c, 0xe8b64d, 3);
        check(0xe8b64d, 0x211b17, 3);
        check(0x746459, 0x211b17, 3);
        check(0xe8b64d, 0x746459, 3);
        check(0x31261f, 0xe8b64d, 3);
    }
    @Test void checkedColorsArePresentInTheStylesheets() throws Exception {
        String theme = read("theme.css");
        String media = read("student-media.css");
        assertTrue(theme.contains("-anuario-control-border: #705A48;"));
        assertTrue(theme.contains("-anuario-blue: #28526C;"));
        assertTrue(media.contains("#746459"));
        assertTrue(media.contains("#e8b64d"));
    }
    private static String read(String name) throws Exception {
        try (var stream = AccessibilityContrastTest.class.getResourceAsStream("css/" + name)) {
            return new String(java.util.Objects.requireNonNull(stream).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    private static void check(int foreground, int background, double threshold) {
        double ratio = AccessibilitySupport.contrast(foreground, background);
        assertTrue(ratio >= threshold, () -> String.format("#%06x / #%06x = %.2f", foreground, background, ratio));
    }
}
