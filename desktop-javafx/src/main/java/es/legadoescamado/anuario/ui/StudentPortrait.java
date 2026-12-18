package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.LocalMediaFiles;
import es.legadoescamado.anuario.characters.ProfilePhotoCache;
import javafx.geometry.Pos;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.stage.FileChooser;
import javafx.beans.binding.Bindings;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;

import java.util.Locale;

/** Muestra el retrato o la inicial del personaje y permite importar una imagen local. */
final class StudentPortrait extends StackPane {
    private final Label initials = new Label();
    private final ImageView photo = new ImageView();
    private final boolean detailPortrait;
    private long revision;
    private ContextMenu photoMenu;
    private Tooltip photoHint;

    StudentPortrait(String role) {
        getStyleClass().add(role);
        detailPortrait = "detail-portrait".equals(role);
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
        long request = ++revision;
        boolean remote = student.remoteVersion() != null && ProfilePhotoCache.supports(student.fotografia());
        var words = student.nombre().strip().split("\\s+");
        initials.setText(initial(words[0]) + (words.length < 2 ? "" : initial(words[words.length - 1])));
        initials.getStyleClass().setAll("label", "students-avatar", houseStyle(student.house()));
        setPhoto(image);
        configureImport(remote ? student.fotografia() : null);
        if (detailPortrait) {
            setAccessibleRole(javafx.scene.AccessibleRole.IMAGE_VIEW);
            setAccessibleText(tr("fotografia_de") + student.nombre());
        }
        if (remote && image == null) {
            ProfilePhotoCache.fetch(student.fotografia()).thenAccept(uri -> {
                if (uri != null) Platform.runLater(() -> {
                    if (revision == request) setPhoto(new Image(uri.toString(),
                            detailPortrait ? 520 : 160, detailPortrait ? 520 : 160, true, true, true));
                });
            });
        }
    }

    private void setPhoto(Image image) {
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
        revision++;
        setPhoto(null);
        configureImport(null);
    }

    static String houseStyle(House house) {
        return "house-" + house.name().toLowerCase(Locale.ROOT);
    }

    static Image image(String path, int size, boolean demo) {
        if (demo) return localImage(path, size);
        if (path == null || path.isBlank()) return null;
        var local = ProfilePhotoCache.localCopy(path);
        if (local != null) return new Image(local.toString(), size, size, true, true, true);
        // Fandom: la descarga asíncrona y la caché se gestionan en show().
        if (ProfilePhotoCache.supports(path)) return null;
        return new Image(path, size, size, true, true, true);
    }

    private void configureImport(String reference) {
        if (!detailPortrait) return;
        if (photoMenu != null) photoMenu.hide();
        if (photoHint != null) Tooltip.uninstall(this, photoHint);
        setOnContextMenuRequested(null);
        photoMenu = null;
        photoHint = null;
        setFocusTraversable(reference != null);
        setAccessibleRoleDescription(reference == null ? null : tr("fotografia_con_menu_de_contexto"));
        setAccessibleText(reference == null ? null : tr("fotografia_original_del_personaje"));
        setAccessibleHelp(reference == null ? null : tr("pulsa_mayus_f10_o_la_tecla_menu"));
        if (reference == null) return;
        var item = new MenuItem(tr("importar_copia_local_de_la_fotografia"));
        item.setOnAction(event -> importPhoto(reference));
        photoMenu = new ContextMenu(item);
        photoHint = new Tooltip(tr("clic_derecho_importar_una_copia_local_de"));
        Tooltip.install(this, photoHint);
        setOnContextMenuRequested(event -> {
            if (event.isKeyboardTrigger()) {
                var bounds = localToScreen(getBoundsInLocal());
                if (bounds != null) photoMenu.show(this, bounds.getMinX(), bounds.getMaxY());
            } else photoMenu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    private void importPhoto(String reference) {
        long request = revision;
        var chooser = new FileChooser();
        chooser.setTitle(tr("seleccionar_copia_autorizada_de_la_fotografia_original"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("imagenes_png_o_jpeg"), "*.png", "*.jpg", "*.jpeg"));
        var owner = getScene() == null ? null : getScene().getWindow();
        var file = chooser.showOpenDialog(owner);
        if (file == null) return;
        ProfilePhotoCache.importPhoto(reference, file.toPath()).whenComplete((uri, error) -> Platform.runLater(() -> {
            // Una foto que llega tarde podría sustituir el retrato del personaje actual.
            if (revision != request) return;
            if (error == null) {
                revision++; // Una descarga anterior no debe reemplazar la copia importada.
                setPhoto(new Image(uri.toString(), 520, 520, true, true, true));
            } else {
                var alert = new Alert(Alert.AlertType.ERROR);
                if (owner != null) alert.initOwner(owner);
                alert.setTitle(tr("fotografia_no_importada"));
                alert.setHeaderText(tr("no_se_pudo_guardar_la_copia_local"));
                alert.setContentText(tr("selecciona_una_imagen_png_o_jpeg_valida"));
                alert.showAndWait();
            }
        }));
    }

    static Image localImage(String path, int size) {
        var resource = LocalMediaFiles.resolve(LocalMediaFiles.defaultMemberStore(), path);
        if (resource == null) {
            return null;
        }
        var image = new Image(resource.toString(), size, size, true, true, true);
        return image.isError() ? null : image;
    }

    private static String initial(String word) {
        return new String(Character.toChars(word.codePointAt(0))).toUpperCase(Locale.ROOT);
    }
}
