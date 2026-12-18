package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import javafx.event.Event;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

/** Conecta los controles de la barra de título personalizada con las acciones de la ventana. */
public final class WindowTitleBarController {
    @FXML private HBox bar;
    @FXML private HBox caption;
    @FXML private Label title;
    @FXML private Button minimize, maximize, close;
    @FXML private ImageView captionLogo;
    @FXML private SVGPath maximizeIcon;

    private Stage stage;
    private WindowManager window;

    @FXML
    private void initialize() {
        for (Button button : new Button[]{minimize, maximize, close}) {
            var path = (SVGPath) button.getGraphic();
            button.setGraphic(null);
            button.setGraphic(Icons.fit(path, "window-symbol", 12));
        }
        var logoSize = ResponsiveLayout.scale(bar).multiply(30);
        captionLogo.fitWidthProperty().bind(logoSize);
        captionLogo.fitHeightProperty().bind(logoSize);
        var clip = new Rectangle();
        clip.widthProperty().bind(bar.widthProperty());
        clip.heightProperty().bind(bar.heightProperty());
        bar.setClip(clip);
    }

    public void attach(Stage stage) {
        this.stage = stage;
        window = new WindowManager(stage, caption);
        title.textProperty().bind(stage.titleProperty());
        bar.visibleProperty().bind(stage.fullScreenProperty().not());
        bar.managedProperty().bind(bar.visibleProperty());
        maximize.disableProperty().bind(stage.resizableProperty().not());
        window.maximizedProperty().addListener((property, before, maximized) -> {
            maximize.setAccessibleText(maximized ? tr("restaurar") : tr("maximizar"));
            maximizeIcon.setContent(maximized ? "M 1 4 H 8 V 11 H 1 Z M 4 4 V 1 H 11 V 8 H 8"
                    : "M 1 1 H 11 V 11 H 1 Z");
        });
    }

    @FXML
    private void minimize() {
        stage.setIconified(true);
    }

    @FXML
    private void toggleMaximize() {
        window.toggleMaximize();
    }

    @FXML
    private void close() {
        Event.fireEvent(stage, new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
    }
}
