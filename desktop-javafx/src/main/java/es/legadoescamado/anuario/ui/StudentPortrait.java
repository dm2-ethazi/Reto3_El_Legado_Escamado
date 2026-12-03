package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import javafx.geometry.Pos;
import javafx.beans.binding.Bindings;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;

import java.util.Locale;

final class StudentPortrait extends StackPane {
    private final Label initials = new Label();
    private final ImageView photo = new ImageView();

    StudentPortrait(String role) {
        getStyleClass().add(role);
        setMinSize(USE_PREF_SIZE, USE_PREF_SIZE);
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        initials.setAlignment(Pos.CENTER);
        initials.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        var side = Bindings.min(widthProperty(), heightProperty());
        photo.setManaged(false);
        photo.fitWidthProperty().bind(side);
        photo.fitHeightProperty().bind(side);
        photo.setPreserveRatio(true);
        photo.setSmooth(true);
        var crop = new Circle();
        var radius = side.divide(2);
        crop.centerXProperty().bind(radius);
        crop.centerYProperty().bind(radius);
        crop.radiusProperty().bind(radius);
        photo.setClip(crop);
        getChildren().addAll(initials, photo);
    }

    void show(CharacterProfile student, Image image) {
        var words = student.nombre().strip().split("\\s+");
        initials.setText(initial(words[0]) + (words.length < 2 ? "" : initial(words[words.length - 1])));
        initials.getStyleClass().setAll("label", "students-avatar", houseStyle(student.house()));
        photo.setViewport(null);
        photo.setImage(image);
        if (image != null) {
            Runnable crop = () -> {
                if (photo.getImage() != image || image.isError() || image.getProgress() < 1) return;
                double side = Math.min(image.getWidth(), image.getHeight());
                if (side > 0) photo.setViewport(new Rectangle2D((image.getWidth() - side) / 2,
                        (image.getHeight() - side) / 2, side, side));
            };
            if (image.getProgress() < 1) image.progressProperty().addListener((p, o, n) -> crop.run());
            crop.run();
        }
    }

    void clear() {
        var image = photo.getImage();
        if (image != null && image.getProgress() < 1) image.cancel();
        photo.setImage(null);
    }

    static String houseStyle(House house) {
        return "house-" + house.name().toLowerCase(Locale.ROOT);
    }

    static Image image(String path, int size, boolean demo) {
        if (demo) return localImage(path, size);
        return path == null ? null : new Image(path, size, size, true, true, true);
    }

    static Image localImage(String path, int size) {
        var resource = path != null && path.startsWith("/images/")
                ? StudentPortrait.class.getResource(path) : null;
        if (resource == null) {
            return null;
        }
        var image = new Image(resource.toExternalForm(), size, size, true, true, true);
        return image.isError() ? null : image;
    }

    private static String initial(String word) {
        return new String(Character.toChars(word.codePointAt(0))).toUpperCase(Locale.ROOT);
    }
}
