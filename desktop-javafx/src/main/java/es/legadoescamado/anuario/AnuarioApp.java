package es.legadoescamado.anuario;

import es.legadoescamado.anuario.ui.ResponsiveLayout;
import es.legadoescamado.anuario.ui.ConfirmationDialog;
import es.legadoescamado.anuario.ui.ShellController;
import es.legadoescamado.anuario.ui.WindowTitleBarController;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;

public class AnuarioApp extends Application {
    private ShellController controller;

    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("ui/shell.fxml"));
        Parent root = loader.load();
        controller = loader.getController();

        stage.titleProperty().bind(controller.windowTitleProperty());
        String icon = getClass().getResource("/images/logos/logo-sin-nombre.png").toExternalForm();
        for (int size : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            stage.getIcons().add(new Image(icon, size, size, true, true));
        }

        boolean nativeTitleBar = getParameters() != null
                && "native".equals(getParameters().getNamed().get("title-bar"));
        if (nativeTitleBar) {
            root.getStyleClass().add("root");
            ResponsiveLayout.configureWindow(stage, new ConfirmationDialog(root), 0);
        } else {
            stage.initStyle(StageStyle.UNDECORATED);
            FXMLLoader barLoader = new FXMLLoader(getClass().getResource("ui/window-title-bar.fxml"));
            HBox bar = barLoader.load();
            var frame = new BorderPane(root);
            frame.setTop(bar);
            root.getStyleClass().add("root");
            ResponsiveLayout.configureWindow(stage, new ConfirmationDialog(frame), ResponsiveLayout.CAPTION_HEIGHT);
            barLoader.<WindowTitleBarController>getController().attach(stage);
        }
        stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH);
        stage.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (ConfirmationDialog.dismiss(stage.getScene()) || controller.confirmMemberFormBeforeClose(stage::close)) event.consume();
        });
        stage.setFullScreenExitHint("Pulsa F11 o Escape para salir de pantalla completa");
        stage.getScene().addEventFilter(KeyEvent.ANY, event -> {
            if (event.getCode() == KeyCode.F11) {
                if (event.getEventType() == KeyEvent.KEY_RELEASED) {
                    stage.setFullScreen(!stage.isFullScreen());
                }
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && event.getEventType() == KeyEvent.KEY_PRESSED
                    && ConfirmationDialog.dismiss(stage.getScene())) {
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && stage.isFullScreen()) {
                if (event.getEventType() == KeyEvent.KEY_PRESSED) {
                    stage.setFullScreen(false);
                }
                event.consume();
            }
        });
        stage.show();
        controller.startMonitoring();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.stopMonitoring();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
