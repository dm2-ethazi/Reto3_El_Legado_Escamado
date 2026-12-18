package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

/** Traslada el mismo reproductor a pantalla completa y lo devuelve a su posición al salir. */
final class VideoPresentation {
    private final BorderPane normal;
    private final BorderPane deck;
    private final String title;
    private final Runnable changed;
    private Stage stage;
    private StackPane host;
    private BorderPane overlay;
    private Node background;
    private Node previousFocus;
    private boolean backgroundDisabled;
    private boolean appWasFullscreen;
    private final ChangeListener<Boolean> fullscreenListener = (obs, old, fullscreen) -> {
        if (!fullscreen) exitFullscreen();
    };

    VideoPresentation(BorderPane normal, BorderPane deck, String title, Runnable changed) {
        this.normal = normal;
        this.deck = deck;
        this.title = title;
        this.changed = changed;
    }

    boolean isFullscreen() { return overlay != null; }

    void toggleFullscreen() {
        if (exitFullscreen() || !expand()) return;
        appWasFullscreen = stage.isFullScreen();
        if (!appWasFullscreen) stage.setFullScreen(true);
        changed.run();
    }

    private boolean expand() {
        if (normal.getScene() == null || !(normal.getScene().getRoot() instanceof StackPane stack)
                || !(normal.getScene().getWindow() instanceof Stage window)
                || stack.getChildren().isEmpty()) return false;
        host = stack;
        stage = window;
        background = stack.getChildren().getFirst();
        backgroundDisabled = background.isDisable();
        previousFocus = normal.getScene().getFocusOwner();
        normal.setCenter(null);
        overlay = new BorderPane(deck);
        overlay.setId("videoPresentation");
        overlay.getStyleClass().add("video-presentation");
        overlay.getStylesheets().add(getClass().getResource("css/student-media.css").toExternalForm());
        overlay.setMinSize(0, 0);
        var modeTitle = new Label(tr("pantalla_completa_2") + title);
        modeTitle.getStyleClass().add("video-presentation-title");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var back = new Button(tr("salir_de_pantalla_completa"), Icons.create("back", "video-icon"));
        back.setId("exitVideoPresentation");
        back.getStyleClass().add("video-back");
        back.setOnAction(event -> exitFullscreen());
        var header = new HBox(modeTitle, spacer, back);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("video-presentation-header");
        overlay.setTop(header);
        background.setDisable(true);
        host.getChildren().add(overlay);
        stage.fullScreenProperty().addListener(fullscreenListener);
        deck.requestFocus();
        return true;
    }

    boolean exitFullscreen() {
        if (!isFullscreen()) return false;
        stage.fullScreenProperty().removeListener(fullscreenListener);
        if (!appWasFullscreen && stage.isFullScreen()) stage.setFullScreen(false);
        overlay.setCenter(null);
        host.getChildren().remove(overlay);
        normal.setCenter(deck);
        if (host instanceof ConfirmationDialog dialog) dialog.restoreDisabledState(background, backgroundDisabled);
        else background.setDisable(backgroundDisabled);
        if (previousFocus != null) previousFocus.requestFocus();
        overlay = null;
        host = null;
        stage = null;
        background = null;
        previousFocus = null;
        changed.run();
        return true;
    }
}
