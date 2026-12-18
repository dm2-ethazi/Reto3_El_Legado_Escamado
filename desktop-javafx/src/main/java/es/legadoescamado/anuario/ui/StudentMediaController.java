package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.AppLog;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MediaRepository;
import es.legadoescamado.anuario.characters.HttpCharacterRepository;
import es.legadoescamado.anuario.characters.ProfilePhotoCache;
import es.legadoescamado.anuario.characters.MediaRepository.Item;
import es.legadoescamado.anuario.characters.MediaRepository.Kind;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.control.skin.SliderSkin;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.FileChooser;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Gestiona la galería del personaje, las transferencias de archivos y el reproductor del visor. */
public final class StudentMediaController {
    @FXML private BorderPane root;
    private final List<Image> pendingImages = new ArrayList<>();
    private final Label feedback = text("");
    private MediaRepository repository;
    private Consumer<CharacterProfile> updated;
    private CharacterProfile member;
    private List<Item> items = List.of();
    private MediaPlayer player;
    private VideoPresentation presentation;
    private Item viewedItem;
    private CompletableFuture<Void> videoTransfer;
    private Path playbackFile;
    private CompletableFuture<Long> probe;
    private javafx.animation.PauseTransition playerTimeout;
    private long request, viewing;
    private boolean active, busy, viewer;

    void configure(MediaRepository repository, Consumer<CharacterProfile> updated) {
        this.repository = repository;
        this.updated = updated;
    }

    void showMember(CharacterProfile member) {
        request++;
        dispose();
        busy = false;
        root.setDisable(false);
        root.setTop(null);
        this.member = member;
        items = List.of();
        if (active && member != null) load("");
        else root.setCenter(null);
    }

    void setActive(boolean active) {
        if (active == this.active) return;
        this.active = active;
        if (active && member != null && !busy) load("");
        else if (!active) {
            if (!busy) request++;
            dispose();
            if (!busy) {
                root.setTop(null);
                root.setCenter(null);
                root.setBottom(null);
            }
        }
    }

    boolean isBusy() { return busy; }

    boolean refreshGallery() {
        if (!active || busy || viewer || member == null) return false;
        load("");
        return true;
    }

    boolean downloadFromViewer() {
        if (!active || busy || viewedItem == null || repository == null) return false;
        download(viewedItem);
        return true;
    }

    boolean deleteViewerItem() {
        if (!active || busy || viewedItem == null || repository == null || !repository.canDelete(viewedItem)) return false;
        delete(viewedItem);
        return true;
    }

    boolean closeViewer() {
        if (!viewer) return false;
        if (presentation != null && presentation.exitFullscreen()) return true;
        Item previous = viewedItem;
        dispose();
        if (repository == null) renderRemote();
        else render("");
        Node gallery = root.getCenter();
        long sequence = viewing;
        if (gallery != null) gallery.requestFocus();
        // Espera a que JavaFX distribuya el nuevo ScrollPane antes de devolver el foco al control.
        Platform.runLater(() -> {
            if (!active || viewer || sequence != viewing || root.getCenter() != gallery) return;
            if (root.getScene() == null) return;
            Node focus = root.getScene().getFocusOwner();
            if (focus != null && focus != gallery) return; // the user already moved elsewhere
            root.applyCss();
            Node target = previous == null ? root.lookup("#viewRemotePortrait")
                    : previous.kind() == Kind.PROFILE ? root.lookup("#viewProfileMedia")
                    : root.lookupAll(".media-preview-action").stream()
                            .filter(node -> java.util.Objects.equals(previous.id(), node.getProperties().get("mediaFocusId")))
                            .findFirst().orElse(null);
            if (target != null) target.requestFocus();
        });
        return true;
    }

    private void dispose() {
        viewing++;
        if (presentation != null) {
            presentation.exitFullscreen();
            presentation = null;
        }
        viewer = false;
        viewedItem = null;
        for (Image image : pendingImages) if (image.getProgress() < 1) image.cancel();
        pendingImages.clear();
        if (playerTimeout != null) {
            playerTimeout.stop();
            playerTimeout = null;
        }
        if (player != null) {
            player.dispose();
            player = null;
        }
        if (videoTransfer != null) {
            videoTransfer.cancel(true);
            videoTransfer = null;
        }
        if (playbackFile != null) {
            removePlaybackFile(playbackFile);
            playbackFile = null;
        }
        if (probe != null) {
            var pending = probe;
            probe = null;
            pending.cancel(false);
            busy = false;
        }
    }

    private void load(String message) {
        root.setBottom(null);
        if (repository == null) {
            renderRemote();
            return;
        }
        long sequence = ++request;
        // Espera a recibir la galería definitiva antes de permitir que se abra el visor.
        // Si se reemplaza una galería provisional, el reproductor podría seguir activo sin verse.
        dispose();
        root.setTop(null);
        root.setCenter(text(tr("cargando_multimedia")));
        repository.findMedia(member.id()).whenComplete((result, failure) -> Platform.runLater(() -> {
            // Descarta la descarga si el usuario ya cambió de solicitud o abandonó el visor.
            if (sequence != request || !active) return;
            root.setTop(null);
            if (failure == null) {
                items = result;
                render(message);
            } else {
                var error = new VBox(text(errorText(failure, tr("no_se_pudo_consultar_la_multimedia"))),
                        button(tr("reintentar"), "retryMedia", "", () -> load("")));
                error.getStyleClass().add("media-layout");
                root.setCenter(error);
            }
        }));
    }

    private void renderRemote() {
        var profile = new VBox(heading(tr("fotografia_de_perfil")));
        profile.getStyleClass().add("detail-panel");
        var portrait = new StudentPortrait("media-portrait");
        Image photo = StudentPortrait.image(member.fotografia(), 250, false);
        if (photo != null) pendingImages.add(photo);
        portrait.show(member, photo);
        profile.getChildren().add(portrait);
        String reference = member.fotografia();
        if (reference == null || reference.isBlank()) {
            profile.getChildren().add(text(tr("sin_fotografia_de_perfil")));
        } else {
            profile.getChildren().add(button(tr("ampliar_fotografia_de_perfil"), "viewRemotePortrait", "",
                    () -> viewImage(tr("fotografia_de_perfil"), null, profileImageSource(reference))));
        }
        var body = new VBox(profile);
        var files = new ArrayList<Item>();
        for (var kind : List.of(Kind.IMAGE, Kind.VIDEO)) {
            try {
                files.addAll(HttpCharacterRepository.galleryItems(member, kind));
                items = List.copyOf(files);
                body.getChildren().add(gallery(kind));
            } catch (IllegalArgumentException invalid) {
                body.getChildren().add(text(kind == Kind.IMAGE ? tr("informacion_de_imagenes_no_disponible")
                        : tr("informacion_de_videos_no_disponible")));
            }
        }
        body.getStyleClass().add("media-layout");
        root.setCenter(scroll(body));
        root.setBottom(null);
    }

    /** Reutiliza el archivo completo descargado para el retrato, sin solicitar otra vez Wikia. */
    static CompletionStage<URI> profileImageSource(String reference) {
        if (reference == null || reference.isBlank()) return CompletableFuture.completedFuture(null);
        if (ProfilePhotoCache.supports(reference)) return ProfilePhotoCache.fetch(reference);
        try {
            return CompletableFuture.completedFuture(URI.create(reference));
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    private CompletionStage<URI> content(Item item) {
        return repository == null ? CompletableFuture.completedFuture(URI.create(item.reference())) : repository.content(item);
    }

    private void render(String message) {
        var profile = items.stream().filter(item -> item.kind() == Kind.PROFILE).findFirst().orElse(null);
        mark(message);
        var header = new VBox(heading(tr("fotografia_de_perfil")));
        header.getStyleClass().add("detail-panel");
        if (profile == null) {
            var avatar = new StudentPortrait("media-portrait");
            Image image = StudentPortrait.image(member.fotografia(), 250, !repository.remote());
            if (image != null) pendingImages.add(image);
            avatar.show(member, image);
            header.getChildren().add(avatar);
            if (member.fotografia() == null) header.getChildren().add(text(tr("sin_fotografia_de_perfil")));
            else header.getChildren().add(button(tr("ampliar_fotografia_de_perfil"), "viewRemotePortrait", "",
                    () -> viewImage(tr("fotografia_de_perfil"), null, profileImageSource(member.fotografia()))));
        } else {
            var preview = thumbnail(profile, tr("ampliar_fotografia_de_perfil"), () -> viewImage(profile));
            preview.setId("viewProfileMedia");
            header.getChildren().add(preview);
        }
        var profileActions = toolbar(button(tr("cambiar_foto_de_perfil"), "changeProfilePhoto", "students-primary", () -> choose(Kind.PROFILE)));
        if (profile != null && repository.canDelete(profile)) profileActions.getChildren().add(button(tr("eliminar_foto_de_perfil"), "deleteProfilePhoto",
                "magic-danger", () -> delete(profile)));
        header.getChildren().add(profileActions);
        AccessibilitySupport.describe(profileActions.getChildren().getFirst(), tr("jpeg_o_png_maximo") + MediaRepository.sizeHint(Kind.PROFILE) + ".");
        header.getChildren().add(text(tr("jpg_o_png_maximo") + MediaRepository.sizeHint(Kind.PROFILE)));
        var body = new VBox(feedback, header, gallery(Kind.IMAGE), gallery(Kind.VIDEO));
        body.getStyleClass().add("media-layout");
        root.setCenter(scroll(body));
        root.setBottom(null);
    }

    private VBox gallery(Kind kind) {
        boolean image = kind == Kind.IMAGE;
        var group = new VBox(heading(image ? tr("imagenes_adicionales") : tr("videos")));
        if (repository != null) {
            var add = button(image ? tr("anadir_imagen") : tr("anadir_video"),
                    image ? "addImage" : "addVideo", "students-primary", () -> choose(kind));
            AccessibilitySupport.describe(add, (image ? tr("jpegOrPng") : repository.remote() ? tr("mp4_o_webm") : "MP4")
                    + tr("maximo") + MediaRepository.sizeHint(kind) + (image ? "." : tr("y_60_segundos")));
            group.getChildren().add(toolbar(add));
        }
        group.getStyleClass().add("detail-panel");
        if (repository != null) group.getChildren().add(text(image
                ? tr("jpg_o_png_maximo") + MediaRepository.sizeHint(kind)
                : (repository.remote() ? tr("mp4_o_webm") : "MP4") + tr("maximo_2") + MediaRepository.sizeHint(kind) + " · 60 s"));
        var entries = items.stream().filter(item -> item.kind() == kind).toList();
        if (entries.isEmpty()) group.getChildren().add(text(image
                ? tr("no_hay_imagenes_adicionales_disponibles") : tr("no_hay_videos_asociados")));
        else {
            var tiles = new TilePane();
            tiles.setId(image ? "imageGallery" : "videoGallery");
            tiles.getStyleClass().add("media-tiles");
            tiles.setMinWidth(0);
            var width = ResponsiveLayout.scale(root).multiply(208);
            for (var item : entries) {
                var card = new VBox();
                card.getStyleClass().addAll("detail-panel", "media-card");
                card.prefWidthProperty().bind(width);
                card.setMinWidth(0);
                Runnable preview = image ? () -> viewImage(item) : () -> viewVideo(item);
                if (image) card.getChildren().add(thumbnail(item, tr("ampliar_imagen") + (tiles.getChildren().size() + 1), preview));
                else {
                    var videoMark = new HBox(Icons.create("media", "detail-action-icon"),
                            text(item.durationMillis() == null ? tr("video") : time(item.durationMillis())));
                    videoMark.getStyleClass().add("media-video-mark");
                    videoMark.setAlignment(Pos.CENTER_LEFT);
                    videoMark.spacingProperty().bind(ResponsiveLayout.scale(root).multiply(8));
                    card.getChildren().add(videoMark);
                }
                var open = button(image ? tr("ver") : tr("reproducir"), "", "", preview);
                open.getStyleClass().add("media-preview-action");
                open.getProperties().put("mediaFocusId", item.id());
                AccessibilitySupport.describe(open, item.name());
                var actions = toolbar(open);
                if (repository != null) {
                    var download = button(tr("descargar"), "", "", () -> download(item));
                    download.getStyleClass().add("media-card-download");
                    AccessibilitySupport.describe(download, tr("descargar_2") + item.name());
                    actions.getChildren().add(download);
                    addDeleteAction(actions, item);
                }
                card.getChildren().add(text(item.name()));
                if (repository == null || repository.remote()) card.getChildren().add(text(item.mime() + " · " + item.bytes() + tr("bytes")));
                card.getChildren().add(actions);
                tiles.getChildren().add(card);
            }
            group.getChildren().add(tiles);
        }
        return group;
    }

    private Button thumbnail(Item item, String accessible, Runnable open) {
        var image = new ImageView();
        image.setPreserveRatio(true);
        var scale = ResponsiveLayout.scale(root);
        image.fitWidthProperty().bind(scale.multiply(164));
        image.fitHeightProperty().bind(scale.multiply(102));
        var button = new Button(tr("cargando_imagen"));
        button.setAccessibleText(accessible);
        AccessibilitySupport.describe(button, item.name());
        button.getStyleClass().addAll("students-action", "media-frame");
        button.setOnAction(event -> open.run());
        long sequence = request;
        content(item).whenComplete((uri, failure) -> Platform.runLater(() -> {
            if (!active || request != sequence || viewer) return;
            if (failure != null) {
                button.setText(tr("imagen_no_disponible"));
                return;
            }
            var source = new Image(uri.toString(), 250, 170, true, true, true);
            pendingImages.add(source);
            Runnable refresh = () -> {
                if (source.isError()) button.setText(tr("imagen_no_disponible"));
                else if (source.getProgress() >= 1) {
                    image.setImage(source);
                    button.setText("");
                    button.setGraphic(image);
                }
            };
            source.progressProperty().addListener((p, o, n) -> refresh.run());
            source.errorProperty().addListener((p, o, n) -> refresh.run());
            refresh.run();
        }));
        return button;
    }

    private void choose(Kind kind) {
        if (busy) return;
        var chooser = new FileChooser();
        chooser.setTitle((kind == Kind.VIDEO ? tr("seleccionar_video") : tr("seleccionar_imagenes"))
                + tr("maximo_3") + MediaRepository.sizeHint(kind) + ")");
        chooser.getExtensionFilters().add(kind == Kind.VIDEO
                ? (repository.remote() ? new FileChooser.ExtensionFilter(tr("video_mp4_o_webm"), "*.mp4", "*.webm")
                        : new FileChooser.ExtensionFilter(tr("video_mp4"), "*.mp4"))
                : new FileChooser.ExtensionFilter(tr("imagenes_jpg_y_png"), "*.jpg", "*.jpeg", "*.png"));
        List<java.io.File> selection;
        if (kind == Kind.IMAGE) selection = chooser.showOpenMultipleDialog(root.getScene().getWindow());
        else {
            var file = chooser.showOpenDialog(root.getScene().getWindow());
            selection = file == null ? List.of() : List.of(file);
        }
        if (selection == null || selection.isEmpty()) return;
        importSelection(kind, selection.stream().map(java.io.File::toPath).toList());
    }

    void importSelection(Kind kind, List<Path> paths) {
        if (busy || paths.isEmpty() || repository == null) return;
        if (!validateFiles(kind, paths)) return;
        long sequence = request;
        Runnable upload = () -> {
            if (active && !busy && request == sequence) importFiles(kind, paths);
        };
        if (kind == Kind.PROFILE && member.fotografia() != null) {
            confirm(tr("cambiar_foto_de_perfil"), tr("la_fotografia_actual_se_sustituira"), paths.getFirst().getFileName().toString(),
                    false, tr("confirmar_cambio"), upload);
        } else {
            String title = switch (kind) {
                case PROFILE -> tr("anadir_foto_de_perfil");
                case IMAGE -> paths.size() == 1 ? tr("anadir_imagen") : tr("anadir_imagenes");
                case VIDEO -> tr("anadir_video");
            };
            ConfirmationDialog.ask(root, new ConfirmationDialog.Spec(title,
                    tr("los_archivos_seleccionados_se_asociaran_a_este"), "media", member,
                    paths.stream().map(path -> path.getFileName().toString()).toList(),
                    ConfirmationDialog.Kind.NORMAL, tr("confirmar_cambios")), upload);
        }
    }

    private boolean validateFiles(Kind kind, List<Path> paths) {
        var problem = MediaFileValidation.check(kind, paths);
        if (problem.isEmpty()) return true;
        mark(problem.get().message());
        ConfirmationDialog.notice(root, problem.get().title(), problem.get().message());
        return false;
    }

    private void importFiles(Kind kind, List<Path> paths) {
        if (!validateFiles(kind, paths)) return;
        if (kind != Kind.VIDEO || repository.remote()) {
            write(repository.importMedia(member.id(), kind, paths, null), tr("archivos_guardados"), kind);
            return;
        }
        busy = true;
        mark(tr("comprobando_video"));
        var current = VideoProbe.duration(paths.getFirst());
        probe = current;
        current.whenComplete((duration, failure) -> Platform.runLater(() -> {
            if (probe != current) return;
            probe = null;
            if (!active) { busy = false; return; }
            if (failure != null) {
                busy = false;
                mark(errorText(failure, tr("no_se_pudo_verificar_el_video")));
            } else write(repository.importMedia(member.id(), kind, paths, duration), tr("video_guardado"), kind);
        }));
    }

    private void delete(Item item) {
        if (busy || !items.contains(item) || !repository.canDelete(item)) return;
        long sequence = request;
        String what = switch (item.kind()) {
            case PROFILE -> tr("la_foto_de_perfil");
            case IMAGE -> tr("la_imagen_2");
            case VIDEO -> tr("el_video_2");
        };
        String consequence = item.kind() == Kind.PROFILE
                ? tr("se_retirara_el_retrato_subido_se_mostrara")
                : tr("se_eliminara_unicamente_el_archivo_seleccionado_de");
        confirm(tr("eliminar_2") + what, consequence,
                item.name(), true, tr("confirmar_eliminacion"), () -> {
                    if (busy || request != sequence || !items.contains(item)) return;
                    boolean wasViewing = viewer;
                    dispose();
                    if (wasViewing) {
                        var status = new VBox(feedback);
                        status.getStyleClass().add("media-layout");
                        root.setCenter(status);
                        root.setBottom(null);
                    }
                    write(repository.deleteMedia(item), tr("archivo_eliminado"));
                });
    }

    private void addDeleteAction(Pane actions, Item item) {
        if (!repository.canDelete(item)) return;
        boolean video = item.kind() == Kind.VIDEO;
        var remove = button(video ? "" : tr("eliminar"), video ? "deleteVideo" : "", "magic-danger", () -> delete(item));
        remove.getStyleClass().add("media-delete-action");
        if (video) {
            remove.setGraphic(Icons.create("delete", "detail-action-icon"));
            remove.setTooltip(new Tooltip(tr("eliminar_video")));
        }
        remove.setAccessibleText(tr("eliminar_2") + item.name());
        actions.getChildren().add(remove);
    }

    private void write(CompletionStage<CharacterProfile> operation, String message) {
        write(operation, message, null);
    }

    private void write(CompletionStage<CharacterProfile> operation, String message, Kind uploadKind) {
        long sequence = request;
        busy = true;
        root.setDisable(true);
        mark(tr("guardando"));
        operation.whenComplete((saved, failure) -> Platform.runLater(() -> {
            if (sequence != request) return;
            busy = false;
            root.setDisable(false);
            if (failure == null) {
                member = saved;
                updated.accept(saved);
                if (active) load(message);
            } else if (active && repository.remote()) {
                if (uploadKind != null && ApiFailure.cause(failure) instanceof ApiFailure.ResponseException response
                        && response.failure().status() == 413) {
                    ConfirmationDialog.notice(root, tr("archivo_demasiado_grande"),
                            tr("el_servidor_ha_rechazado_el_tamano_del")
                            + (uploadKind == Kind.VIDEO ? tr("videoFiles") : tr("images")) + tr("es")
                            + MediaRepository.sizeHint(uploadKind)
                            + tr("si_el_archivo_esta_dentro_de_ese"));
                }
                refreshAfterFailure(errorText(failure, tr("no_se_confirmo_toda_la_operacion_se")));
            } else if (active) {
                if (root.getCenter() instanceof VBox) render(errorText(failure, tr("no_se_pudo_guardar_el_cambio")));
                else mark(errorText(failure, tr("no_se_pudo_guardar_el_cambio")));
            }
        }));
    }

    // Una parte del lote puede haberse guardado antes del fallo. Vuelve a consultar la galería.
    private void refreshAfterFailure(String message) {
        if (!(repository instanceof CharacterRepository characters)) {
            load(message);
            return;
        }
        long sequence = ++request;
        root.setCenter(text(tr("actualizando_la_ficha")));
        characters.loadDetail(member.id()).whenComplete((current, failure) -> Platform.runLater(() -> {
            if (!active || request != sequence) return;
            if (failure == null && current.isPresent()) {
                member = current.orElseThrow();
                updated.accept(member);
            }
            load(message);
        }));
    }

    private void download(Item item) {
        var chooser = new DirectoryChooser();
        chooser.setTitle(tr("seleccionar_carpeta_para_guardar_la_copia"));
        var directory = chooser.showDialog(root.getScene().getWindow());
        if (directory == null) return;
        String name = safeName(item);
        Path path = directory.toPath().resolve(name);
        if (java.nio.file.Files.exists(path)) confirm(tr("sobrescribir_archivo"), tr("se_reemplazara_la_copia_que_existe_en"),
                name, true, tr("confirmar_sustitucion"), () -> download(item, path, true));
        else download(item, path, false);
    }

    static String safeName(Item item) {
        String name = item.name().replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").strip();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = name.replaceAll("[. ]+$", "");
        if (name.isBlank() || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")) {
            name = "archivo-" + item.id();
        }
        return name + switch (item.mime()) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            case "video/webm" -> ".webm";
            default -> ".mp4";
        };
    }

    void download(Item item, Path path, boolean replace) {
        long sequence = request, visible = viewing;
        repository.download(item, path, replace).whenComplete((ignored, failure) -> Platform.runLater(() -> {
            if (active && sequence == request && visible == viewing) {
                mark(failure == null ? tr("copia_guardada") : errorText(failure, tr("no_se_pudo_guardar_la_copia")));
            }
        }));
    }

    private void confirm(String title, String message, String name, boolean destructive, String label, Runnable action) {
        ConfirmationDialog.ask(root, new ConfirmationDialog.Spec(title, message, destructive ? "delete" : "media",
                member, List.of(name), destructive ? ConfirmationDialog.Kind.DESTRUCTIVE : ConfirmationDialog.Kind.NORMAL, label), action);
    }

    private void viewImage(Item item) {
        viewImage(item.name(), item, content(item));
    }

    private void viewImage(String title, Item item, CompletionStage<java.net.URI> source) {
        dispose();
        viewer = true;
        long sequence = viewing;
        var view = new ImageView();
        view.setAccessibleText(title);
        view.setPreserveRatio(true);
        var frame = new StackPane(view);
        var scroll = scroll(frame);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setFitToHeight(true);
        scroll.setPannable(true);
        var zoom = new javafx.beans.property.SimpleDoubleProperty(1);
        view.fitWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.max(1, scroll.getViewportBounds().getWidth() * zoom.get()), scroll.viewportBoundsProperty(), zoom));
        view.fitHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.max(1, scroll.getViewportBounds().getHeight() * zoom.get()), scroll.viewportBoundsProperty(), zoom));
        var images = items.stream().filter(media -> media.kind() == Kind.IMAGE).toList();
        int index = images.indexOf(item);
        var controls = toolbar(button(tr("acercar"), "zoomMedia", "", () -> zoom.set(Math.min(3, zoom.get() + 0.25))),
                button(tr("alejar"), "zoomOutMedia", "", () -> zoom.set(Math.max(0.5, zoom.get() - 0.25))),
                button(tr("ajustar"), "fitImage", "", () -> zoom.set(1)));
        if (index > 0) controls.getChildren().add(button(tr("anterior"), "previousImage", "", () -> viewImage(images.get(index - 1))));
        if (index >= 0 && index < images.size() - 1) {
            controls.getChildren().add(button(tr("siguiente"), "nextImage", "", () -> viewImage(images.get(index + 1))));
        }
        showViewer(title, item, scroll, controls);
        scroll.setAccessibleText(tr("visor_de_imagen") + title);
        AccessibilitySupport.describe(scroll, tr("usa_tab_para_acceder_a_los_controles"));
        scroll.requestFocus();
        mark(tr("cargando_imagen"));
        source.whenComplete((uri, failure) -> Platform.runLater(() -> {
            if (!active || sequence != viewing) return;
            if (failure != null || uri == null) { mark(tr("imagen_no_disponible_2")); return; }
            try {
                var picture = new Image(uri.toString(), 2200, 1700, true, true, true);
                pendingImages.add(picture);
                view.setImage(picture);
                Runnable refresh = () -> {
                    if (!active || sequence != viewing) return;
                    if (picture.isError()) mark(tr("no_se_pudo_abrir_la_imagen"));
                    else if (picture.getProgress() >= 1) mark("");
                };
                picture.errorProperty().addListener((p, o, n) -> refresh.run());
                picture.progressProperty().addListener((p, o, n) -> refresh.run());
                refresh.run();
            } catch (IllegalArgumentException invalid) {
                mark(tr("no_se_pudo_abrir_la_imagen"));
            }
        }));
    }

    /** Excluir MediaView del diseño evita que el tamaño del vídeo determine el del visor. */
    static StackPane videoViewport(MediaView view) {
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setManaged(false);
        var frame = new StackPane(view);
        frame.setId("videoViewport");
        frame.getStyleClass().add("video-viewport");
        frame.setMinSize(0, 0);
        frame.setPrefSize(0, 0);
        frame.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        var bounds = new javafx.scene.shape.Rectangle();
        bounds.widthProperty().bind(frame.widthProperty());
        bounds.heightProperty().bind(frame.heightProperty());
        frame.setClip(bounds);
        view.fitWidthProperty().bind(javafx.beans.binding.Bindings.max(1, frame.widthProperty()));
        view.fitHeightProperty().bind(javafx.beans.binding.Bindings.max(1, frame.heightProperty()));
        view.layoutXProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> (frame.getWidth() - view.getLayoutBounds().getWidth()) / 2 - view.getLayoutBounds().getMinX(),
                frame.widthProperty(), view.layoutBoundsProperty()));
        view.layoutYProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> (frame.getHeight() - view.getLayoutBounds().getHeight()) / 2 - view.getLayoutBounds().getMinY(),
                frame.heightProperty(), view.layoutBoundsProperty()));
        return frame;
    }

    private void viewVideo(Item item) {
        dispose();
        viewer = true;
        long sequence = viewing;
        var view = new MediaView();
        var frame = videoViewport(view);
        var controls = new VideoControls();
        var status = text(tr("cargando_video"));
        status.setId("videoStatus");
        status.getStyleClass().add("video-status");
        status.setMinHeight(Region.USE_PREF_SIZE);
        status.setWrapText(false);
        status.setTextOverrun(OverrunStyle.ELLIPSIS);
        var deck = new BorderPane(frame, null, null, new VBox(controls.panel, status), null);
        deck.getStyleClass().add("video-deck");
        deck.setFocusTraversable(true);
        deck.setAccessibleRoleDescription(tr("reproductor_de_video"));
        deck.setAccessibleText(tr("reproductor_de_video_2") + item.name());
        AccessibilitySupport.describe(deck, tr("espacio_reproduce_o_pausa_izquierda_y_derecha"));
        deck.addEventFilter(KeyEvent.ANY, controls::handleKeyboard);
        deck.setMinSize(0, 0);
        deck.getStylesheets().add(getClass().getResource("css/student-media.css").toExternalForm());
        showViewer(item, deck, toolbar());
        presentation = new VideoPresentation((BorderPane) root.getCenter(), deck, item.name(), controls::refreshFullscreen);
        deck.requestFocus();
        frame.setOnMouseClicked(event -> {
            deck.requestFocus();
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY && event.getClickCount() == 2
                    && presentation != null) {
                presentation.toggleFullscreen();
                event.consume();
            }
        });
        playbackSource(item).whenComplete((uri, failure) -> Platform.runLater(() -> {
            if (!active || sequence != viewing) return;
            if (failure != null) {
                AppLog.event(java.util.logging.Level.WARNING, "Multimedia", "Vídeo no disponible", failure);
                status.setText(errorText(failure, tr("video_no_disponible")));
                return;
            }
            try {
                var media = new Media(uri.toString());
                var playback = new MediaPlayer(media);
                player = playback;
                view.setMediaPlayer(playback);
                Runnable invalid = () -> {
                    if (sequence != viewing || player != playback) return;
                    AppLog.event(java.util.logging.Level.WARNING, "Multimedia", "Error o espera agotada al reproducir vídeo",
                            playback.getError() != null ? playback.getError() : media.getError());
                    view.setMediaPlayer(null);
                    playback.dispose();
                    player = null;
                    if (playerTimeout != null) playerTimeout.stop();
                    controls.setPlaybackAvailable(false);
                    status.setText(tr("no_se_pudo_reproducir_el_video_puedes"));
                    status.setTooltip(new Tooltip(tr("comprueba_los_codecs_disponibles_o_abre_la")));
                };
                playerTimeout = new javafx.animation.PauseTransition(Duration.seconds(12));
                playerTimeout.setOnFinished(event -> invalid.run());
                playerTimeout.play();
                playback.setOnError(invalid);
                media.setOnError(invalid);
                playback.setOnReady(() -> {
                    if (sequence != viewing || player != playback) return;
                    playerTimeout.stop();
                    status.setText(item.mime() + " · " + String.format(java.util.Locale.ROOT, "%.1f MiB", item.bytes() / 1048576d));
                    AppLog.info("Multimedia", "Vídeo preparado para reproducción");
                    controls.attach(playback);
                });
                if (playback.getError() != null || media.getError() != null) invalid.run();
            } catch (RuntimeException error) {
                AppLog.event(java.util.logging.Level.SEVERE, "Multimedia", "Error al abrir vídeo", error);
                view.setMediaPlayer(null);
                if (playerTimeout != null) playerTimeout.stop();
                if (player != null) { player.dispose(); player = null; }
                controls.setPlaybackAvailable(false);
                status.setText(tr("no_se_pudo_reproducir_el_video_puedes"));
            }
        }));
    }

    private CompletionStage<java.net.URI> playbackSource(Item item) {
        if (repository == null || !repository.remote()) return content(item);
        try {
            var file = java.nio.file.Files.createTempFile("anuario-video-",
                    item.mime().equals("video/webm") ? ".webm" : ".mp4");
            playbackFile = file;
            videoTransfer = repository.download(item, file, true).toCompletableFuture();
            return videoTransfer.thenApply(ignored -> file.toUri());
        } catch (java.io.IOException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private static void removePlaybackFile(Path file) {
        CompletableFuture.runAsync(() -> {
            try { java.nio.file.Files.deleteIfExists(file); }
            catch (java.io.IOException error) { file.toFile().deleteOnExit(); }
        });
    }

    private final class VideoControls {
        private final VBox panel = new VBox();
        private final Slider seek = new Slider(0, 1, 0);
        private final Slider volume = new Slider(0, 1, 0.65);
        private final Label elapsed = text("0:00");
        private final Label total = text("0:00");
        private final Button play = iconButton(tr("reproducir"), "playVideo", "video-play", this::togglePlayback);
        private final Button mute = iconButton(tr("silenciar"), "muteVideo", "video-volume", () -> {
            if (player != null) player.setMute(!player.isMute());
        });
        private final Button reset = iconButton(tr("reiniciar"), "restartVideo", "video-restart", () -> {
            if (player != null) reposition(Duration.ZERO);
        });
        private final Button full = iconButton(tr("pantalla_completa"), "fullscreenVideo", "video-full", () -> {
            if (presentation != null) presentation.toggleFullscreen();
        });
        private boolean ended;
        private boolean initialPositionPending = true;

        VideoControls() {
            panel.getStyleClass().add("video-controls");
            seek.setId("mediaSeek");
            seek.getStyleClass().add("video-seek");
            seek.setSkin(new VideoSeekSkin(seek));
            seek.setAccessibleText(tr("posicion_de_reproduccion"));
            seek.accessibleHelpProperty().bind(javafx.beans.binding.Bindings.concat(tr("tiempo_transcurrido"), elapsed.textProperty(), tr("de"), total.textProperty(), tr("usa_izquierda_y_derecha_para_desplazar_cinco")));
            seek.setMaxWidth(Double.MAX_VALUE);
            seek.setMinWidth(0);
            HBox.setHgrow(seek, Priority.ALWAYS);
            elapsed.getStyleClass().add("video-time");
            total.getStyleClass().add("video-time");
            elapsed.setWrapText(false);
            total.setWrapText(false);
            elapsed.setMinWidth(Region.USE_PREF_SIZE);
            total.setMinWidth(Region.USE_PREF_SIZE);
            var timeline = new HBox(elapsed, seek, total);
            timeline.setAlignment(Pos.CENTER);
            timeline.getStyleClass().add("video-timeline");
            volume.setId("mediaVolume");
            volume.setAccessibleText(tr("volumen"));
            AccessibilitySupport.describe(volume, tr("usa_arriba_y_abajo_para_ajustar_el"));
            volume.setPrefWidth(84);
            volume.setMinWidth(35);
            volume.setMaxWidth(110);
            play.getStyleClass().add("video-primary");
            var spacer = new Region();
            spacer.setMinWidth(0);
            HBox.setHgrow(spacer, Priority.ALWAYS);
            var row = new HBox(play, reset, mute, volume, spacer, full);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("video-button-row");
            panel.getChildren().addAll(timeline, row);
            setPlaybackAvailable(false);
        }

        void setPlaybackAvailable(boolean available) {
            for (Node node : List.of(play, reset, mute, seek, volume)) node.setDisable(!available);
        }

        private void handleKeyboard(KeyEvent event) {
            if (event.isControlDown() || event.isAltDown() || event.isMetaDown() || event.isShiftDown()) return;
            KeyCode key = event.getCode();
            // Cuando un botón tiene el foco, la barra espaciadora debe activarlo.
            if (key == KeyCode.SPACE && event.getTarget() instanceof javafx.scene.control.ButtonBase) return;
            if (key == KeyCode.SPACE || key == KeyCode.M || key == KeyCode.F) {
                if (event.getEventType() == KeyEvent.KEY_RELEASED) {
                    switch (key) {
                        case SPACE -> play.fire();
                        case M -> mute.fire();
                        case F -> full.fire();
                        default -> { }
                    }
                }
                event.consume();
            } else if (key == KeyCode.LEFT || key == KeyCode.RIGHT || key == KeyCode.HOME || key == KeyCode.END
                    || key == KeyCode.UP || key == KeyCode.DOWN) {
                if (event.getEventType() == KeyEvent.KEY_PRESSED && player != null && !play.isDisabled()) {
                    switch (key) {
                        case UP -> volume.setValue(Math.min(volume.getMax(), volume.getValue() + 0.05));
                        case DOWN -> volume.setValue(Math.max(volume.getMin(), volume.getValue() - 0.05));
                        case LEFT -> seekByKeyboard(seek.getValue() - 5000);
                        case RIGHT -> seekByKeyboard(seek.getValue() + 5000);
                        case HOME -> seekByKeyboard(seek.getMin());
                        case END -> seekByKeyboard(seek.getMax());
                        default -> { }
                    }
                }
                event.consume();
            }
        }

        private void seekByKeyboard(double millis) {
            if (seek.isDisabled()) return;
            double position = Math.clamp(millis, seek.getMin(), seek.getMax());
            if (!ended || position < seek.getMax()) reposition(Duration.millis(position));
        }

        void refreshFullscreen() {
            boolean fullscreen = presentation.isFullscreen();
            setIcon(full, fullscreen ? tr("salir_de_pantalla_completa") : tr("pantalla_completa"),
                    fullscreen ? "video-exit-full" : "video-full");
        }

        void togglePlayback() {
            if (player == null) return;
            if (!ended && player.getStatus() == MediaPlayer.Status.PLAYING) player.pause();
            else {
                if (ended) seekTo(Duration.ZERO);
                player.play();
                // En el primer arranque, posiciona el flujo igual que el botón Reiniciar.
                // No reinicia las reanudaciones ni una posición elegida previamente.
                if (initialPositionPending) seekTo(Duration.ZERO);
                refreshPlaybackIcon(player.getStatus());
            }
        }

        private void showPosition(Duration position) {
            if (!seek.isDisabled()) seek.setValue(position.toMillis());
            elapsed.setText(time(Math.round(position.toMillis())));
        }

        private void seekTo(Duration position) {
            initialPositionPending = false;
            ended = false;
            player.seek(position);
            showPosition(position);
        }

        private void reposition(Duration position) {
            boolean wasEnded = ended;
            seekTo(position);
            // Retroceder desde el final puede reanudar el vídeo aunque el estado siga siendo PLAYING.
            if (wasEnded) player.pause();
        }

        private void seekFromSlider() {
            if (player != null && (!ended || seek.getValue() < seek.getMax())) {
                reposition(Duration.millis(seek.getValue()));
            }
        }

        private void refreshPlaybackIcon(MediaPlayer.Status status) {
            boolean playing = status == MediaPlayer.Status.PLAYING && !ended;
            setIcon(play, playing ? tr("pausar") : tr("reproducir"), playing ? "video-pause" : "video-play");
        }

        private void updateDuration(Duration duration) {
            boolean seekable = duration != null && !duration.isUnknown() && !duration.isIndefinite()
                    && duration.greaterThan(Duration.ZERO);
            seek.setDisable(!seekable);
            if (seekable) seek.setMax(duration.toMillis());
            total.setText(seekable ? time(Math.round(duration.toMillis())) : "--:--");
            if (ended && seekable) showPosition(duration);
        }

        void attach(MediaPlayer playback) {
            setPlaybackAvailable(true);
            updateDuration(playback.getTotalDuration());
            playback.totalDurationProperty().addListener((p, o, n) -> updateDuration(n));
            playback.currentTimeProperty().addListener((p, o, n) -> {
                if (!ended && !seek.isValueChanging() && !seek.isPressed()) showPosition(n);
            });
            seek.valueProperty().addListener((p, o, n) -> {
                if (seek.isPressed() || seek.isValueChanging()) elapsed.setText(time(Math.round(n.doubleValue())));
            });
            seek.setOnMouseReleased(event -> {
                if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY) seekFromSlider();
            });
            seek.setOnKeyReleased(event -> {
                switch (event.getCode()) {
                    case LEFT, RIGHT, UP, DOWN, HOME, END -> seekFromSlider();
                    default -> { }
                }
            });
            playback.volumeProperty().bind(volume.valueProperty());
            playback.muteProperty().addListener((p, o, muted) -> setIcon(mute,
                    muted ? tr("activar_sonido") : tr("silenciar"), muted ? "video-muted" : "video-volume"));
            playback.statusProperty().addListener((p, o, n) -> refreshPlaybackIcon(n));
            playback.setOnEndOfMedia(() -> {
                // El reloj puede marcar la duración total antes de que termine la reproducción.
                ended = true;
                updateDuration(playback.getTotalDuration());
                playback.pause();
                refreshPlaybackIcon(playback.getStatus());
            });
        }
    }

    private static final class VideoSeekSkin extends SliderSkin {
        private final Region track;
        private final Region thumb;
        private double paintedPercent = -1;

        VideoSeekSkin(Slider slider) {
            super(slider);
            track = (Region) slider.lookup(".track");
            thumb = (Region) slider.lookup(".thumb");
            thumb.layoutXProperty().addListener(observable -> paintProgress());
            paintProgress();
        }

        @Override
        protected void layoutChildren(double x, double y, double width, double height) {
            super.layoutChildren(x, y, width, height);
            // Calcula el recorrido del deslizador antes de que JavaFX redondee las coordenadas de la pista.
            double start = snapPositionX(x + thumb.getWidth() / 2);
            double length = snapSizeX(width - thumb.getWidth());
            double top = thumb.getLayoutY() + (thumb.getHeight() - track.getHeight()) / 2;
            track.resizeRelocate(start, top, length, track.getHeight());
            paintProgress();
        }

        private void paintProgress() {
            double thumbCenter = thumb.getLayoutX() + thumb.getWidth() / 2;
            double percent = track.getWidth() > 0
                    ? Math.clamp(100 * (thumbCenter - track.getLayoutX()) / track.getWidth(), 0, 100)
                    : 0;
            if (percent == paintedPercent) return;
            paintedPercent = percent;
            String stop = java.math.BigDecimal.valueOf(percent).toPlainString() + "%";
            track.setStyle("-video-track: linear-gradient(to right, #e8b64d 0%, #e8b64d " + stop
                    + ", #746459 " + stop + ", #746459 100%);");
        }
    }

    private static Button iconButton(String description, String id, String icon, Runnable action) {
        var button = new Button();
        button.setId(id);
        button.getStyleClass().add("video-icon-button");
        button.setOnAction(event -> action.run());
        setIcon(button, description, icon);
        return button;
    }

    private static void setIcon(Button button, String description, String icon) {
        button.setGraphic(Icons.create(icon, "video-icon"));
        button.setAccessibleText(description);
        if (button.getTooltip() == null) button.setTooltip(new Tooltip(description));
        else button.getTooltip().setText(description);
    }

    private void showViewer(Item item, Node view, FlowPane controls) {
        showViewer(item.name(), item, view, controls);
    }

    private void showViewer(String name, Item item, Node view, FlowPane controls) {
        viewedItem = item;
        var title = heading(name);
        var panel = new BorderPane(view, new VBox(title, feedback), null, null, null);
        panel.setId("preview");
        panel.getStyleClass().add("media-viewer");
        if (item != null && repository != null) {
            controls.getChildren().add(button(tr("descargar"), "downloadMedia", "", this::downloadFromViewer));
            addDeleteAction(controls, item);
        }
        controls.getChildren().add(button(tr("cerrar_visor"), "closeMediaViewer", "", this::closeViewer));
        var footer = new VBox(controls);
        footer.getStyleClass().add("media-controls");
        root.setCenter(panel);
        root.setBottom(footer);
        mark("");
    }

    private void mark(String message) {
        feedback.setId("mediaFeedback");
        feedback.setText(message);
        StudentDetailController.setShown(feedback, !message.isEmpty());
    }

    private static String errorText(Throwable failure, String fallback) {
        var error = failure instanceof CompletionException ? failure.getCause() : failure;
        if (error instanceof ApiFailure.ResponseException response) return response.failure().diagnostic();
        if (error instanceof es.legadoescamado.anuario.characters.MagicRepository.MagicException) {
            return tr("la_ficha_o_el_archivo_ha_cambiado");
        }
        if (error instanceof IllegalArgumentException) return error.getMessage();
        if (error instanceof es.legadoescamado.anuario.api.ApiClient.OperationTimeout timeout) return timeout.getMessage();
        if (error instanceof es.legadoescamado.anuario.api.ApiClient.ConnectionFailure connection) return connection.getMessage();
        if (error instanceof es.legadoescamado.anuario.api.ApiClient.ProtocolFailure protocol) return protocol.getMessage();
        if (error instanceof java.io.UncheckedIOException io) error = io.getCause();
        if (error instanceof java.io.IOException io) {
            String message = io.getMessage();
            if (message != null && (message.startsWith("El archivo ") || message.startsWith("El vídeo ")
                    || message.startsWith("Selecciona ") || message.startsWith("No se encontró")
                    || message.startsWith("No se pudo determinar") || message.startsWith("El medio ")
                    || message.startsWith("El tamaño ") || message.startsWith("La descarga "))) return message;
        }
        return fallback;
    }

    private static String time(long millis) {
        long seconds = millis / 1000;
        return "%d:%02d".formatted(seconds / 60, seconds % 60);
    }

    private static ScrollPane scroll(Node content) {
        var pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.getStyleClass().addAll("detail-scroll", "anuario-scroll");
        return pane;
    }

    private static FlowPane toolbar(Node... buttons) {
        var row = new FlowPane(buttons);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("media-toolbar");
        return row;
    }

    private static Button button(String text, String id, String style, Runnable action) {
        var button = new Button(text);
        if (!id.isEmpty()) button.setId(id);
        button.getStyleClass().addAll("students-action", "magic-action");
        if (!style.isEmpty()) button.getStyleClass().add(style);
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Label heading(String title) {
        var label = text(title);
        label.getStyleClass().add("detail-field-title");
        return label;
    }

    private static Label text(String value) {
        var label = new Label(value);
        label.setMinWidth(0);
        label.setWrapText(true);
        return label;
    }
}
