package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** Asocia instrucciones y errores accesibles a cada campo sin modificar el valor introducido. */
final class AccessibilitySupport {
    private static final String INSTRUCTIONS = AccessibilitySupport.class.getName() + ".instructions";

    private AccessibilitySupport() { }

    static void describe(Node field, String instructions) {
        field.getProperties().put(INSTRUCTIONS, instructions);
        field.setAccessibleHelp(instructions);
    }

    static void error(Node field, String message) {
        String instructions = (String) field.getProperties().getOrDefault(INSTRUCTIONS, "");
        field.setAccessibleHelp(message == null || message.isBlank() ? instructions
                : tr("error") + message + (instructions.isBlank() ? "" : " " + instructions));
    }

    static void field(Label label, Node field, String instructions) {
        label.setLabelFor(field);
        describe(field, instructions);
    }

    static void fieldError(Node field, Label error, String instructions) {
        field.accessibleHelpProperty().bind(Bindings.createStringBinding(() ->
                error.isVisible() && !error.getText().isBlank()
                        ? tr("error") + error.getText() + " " + instructions : instructions,
                error.visibleProperty(), error.textProperty()));
    }

    /** Calcula la luminancia relativa según WCAG a partir de canales sRGB entre 0 y 255. */
    static double contrast(int first, int second) {
        double a = luminance(first), b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear((rgb >> 16) & 255) + 0.7152 * linear((rgb >> 8) & 255)
                + 0.0722 * linear(rgb & 255);
    }

    private static double linear(int value) {
        double channel = value / 255.0;
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
