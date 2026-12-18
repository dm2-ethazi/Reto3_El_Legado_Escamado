package es.legadoescamado.anuario.ui;

import javafx.scene.Group;
import javafx.beans.binding.Bindings;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;

/** Crea los iconos de la interfaz y ajusta su tamaño al espacio disponible. */
final class Icons {
    private static final double VIEW_BOX_SIZE = 24;
    private Icons() {
    }

    static StackPane create(String name, String role) {
        SVGPath path = new SVGPath();
        path.setContent(switch (name) {
            case "book" -> "M12 8 Q8 3 3 5 L1 16 Q7 13 12 18 Q17 13 23 16 L21 5 Q16 3 12 8 Z M12 8 V18 M1 19 Q7 16 12 20 Q17 16 23 19";
            case "language" -> "M12 2 A10 10 0 1 1 12 22 A10 10 0 1 1 12 2 M2 12 H22 M12 2 C6 7 6 17 12 22 C18 17 18 7 12 2";
            case "home" -> "M2 11 L12 3 L22 11 M5 10 V21 H19 V10 M10 21 V15 H14 V21";
            case "back" -> "M21 12 H3 M11 4 L3 12 L11 20";
            case "students" -> "M15.5 7 A3.5 3.5 0 1 1 8.5 7 A3.5 3.5 0 1 1 15.5 7 M6 21 V18 C6 12 18 12 18 18 V21 M5 5 C1 5 1 11 5 11 M19 5 C23 5 23 11 19 11 M2 19 V16 Q2 14 4 14 M22 19 V16 Q22 14 20 14";
            case "search" -> "M16 10 A6 6 0 1 1 4 10 A6 6 0 1 1 16 10 M14.5 14.5 L21 21";
            case "view" -> "M2 12 Q12 -1 22 12 Q12 25 2 12 Z M15 12 A3 3 0 1 1 9 12 A3 3 0 1 1 15 12";
            case "edit" -> "M4 16 L16 4 Q18 2 20 4 L21 5 Q23 7 21 9 L9 21 L3 22 Z M14 6 L19 11";
            case "delete" -> "M3 6 H21 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17";
            case "location" -> "M20 10 C20 15 12 22 12 22 C12 22 4 15 4 10 A8 8 0 0 1 20 10 Z M15 10 A3 3 0 1 1 9 10 A3 3 0 1 1 15 10";
            case "copy" -> "M8 8 H21 V22 H8 Z M16 5 V2 H3 V16 H5";
            case "add" -> "M12 4 V20 M4 12 H20";
            case "save" -> "M4 3 H17 L21 7 V21 H3 V3 Z M7 3 V9 H16 V3 M7 21 V14 H17 V21";
            case "cancel" -> "M5 5 L19 19 M19 5 L5 19";
            case "patronus" -> "M9 10 L5 7 L3 3 M5 7 L2 7 M15 10 L19 7 L21 3 M19 7 L22 7 M12 9 L17 12 L15 19 L12 22 L9 19 L7 12 Z";
            case "wand" -> "M3 21 L15 9 M17 6 V2 M15 4 H19 M20 10 H23 M22 8 V12 M8 8 V4 M6 6 H10";
            case "video-play" -> "M8 5 L20 12 L8 19 Z";
            case "video-pause" -> "M8 5 V19 M16 5 V19";
            case "video-restart" -> "M4 10 A8 8 0 1 1 5 17 M4 3 V10 H11";
            case "video-volume" -> "M3 9 H7 L12 5 V19 L7 15 H3 Z M16 8 Q20 12 16 16 M19 5 Q26 12 19 19";
            case "video-muted" -> "M3 9 H7 L12 5 V19 L7 15 H3 Z M16 9 L22 15 M22 9 L16 15";
            case "video-full" -> "M3 9 V3 H9 M15 3 H21 V9 M21 15 V21 H15 M9 21 H3 V15";
            case "video-exit-full" -> "M3 9 H9 V3 M15 3 V9 H21 M21 15 H15 V21 M9 21 V15 H3";
            case "media" -> "M3 4 H21 V20 H3 Z M3 18 L9 11 L13 15 L16 12 L21 17 M17 8 H17.2";
            case "reports" -> "M5 2 H14 L20 8 V22 H5 Z M14 2 V8 H20 M8 12 H17 M8 16 H17";
            case "sync" -> "M20 9 A8 8 0 0 0 6 5 L3 8 M3 3 V8 H8 M4 15 A8 8 0 0 0 18 19 L21 16 M16 16 H21 V21";
            case "settings" -> "M9 3 H15 L16 6 L20 7 L22 12 L19 15 L19 19 L15 21 L12 19 L9 21 L5 19 L5 15 L2 12 L4 7 L8 6 Z M15 12 A3 3 0 1 1 9 12 A3 3 0 1 1 15 12";
            case "about" -> "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M12 11 V17 M12 7 V7.3";
            case "keyboard" -> "M2 5 H22 V19 H2 Z M6 9 H7 M11 9 H12 M16 9 H18 M6 14 H7 M10 14 H17";
            case "check" -> "M4 12 L9 17 L20 6";
            case "warning" -> "M12 3 L22 21 H2 Z M12 9 V14 M12 17 V17.2";
            case "disconnected" -> "M3 8 A14 14 0 0 1 21 8 M6 12 A9 9 0 0 1 18 12 M10 16 A3 3 0 0 1 14 16 M4 4 L20 20";
            default -> throw new IllegalArgumentException("Icono desconocido: " + name);
        });
        path.getStyleClass().add("line-icon");
        return fit(path, role, VIEW_BOX_SIZE);
    }

    static StackPane fit(SVGPath path, String role, double viewBoxSize) {
        Group drawing = new Group(path);
        StackPane box = new StackPane(new Group(drawing));
        box.getStyleClass().add(role);
        box.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        var ratio = Bindings.min(box.widthProperty(), box.heightProperty()).divide(viewBoxSize);
        Scale scale = new Scale();
        scale.xProperty().bind(ratio);
        scale.yProperty().bind(ratio);
        drawing.getTransforms().add(scale);
        box.setMouseTransparent(true);
        return box;
    }
}
