package es.legadoescamado.anuario;

import es.legadoescamado.anuario.ui.ResponsiveLayout;
import es.legadoescamado.anuario.ui.ConfirmationDialog;
import es.legadoescamado.anuario.ui.StudentLocationController;
import es.legadoescamado.anuario.ui.ShellController;
import es.legadoescamado.anuario.ui.WindowTitleBarController;
import es.legadoescamado.anuario.config.Texts;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;

/** Inicia JavaFX, prepara la ventana principal y libera los recursos de la sesión al salir. */
public class AnuarioApp extends Application {
    private ShellController controller;
    private Thread.UncaughtExceptionHandler previousHandler;

    @Override
    public void start(Stage stage) throws Exception {
        AppLog.start();
        try {
            previousHandler = Thread.currentThread().getUncaughtExceptionHandler();
            Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
                AppLog.event(java.util.logging.Level.SEVERE, "JavaFX", "Excepción no controlada", error);
                if (previousHandler != null) previousHandler.uncaughtException(thread, error);
            });
            open(stage);
        } catch (Exception error) {
            AppLog.event(java.util.logging.Level.SEVERE, "JavaFX", "Error de inicio", error);
            Thread.currentThread().setUncaughtExceptionHandler(previousHandler);
            AppLog.stop();
            throw error;
        }
    }

    private void open(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("ui/fxml/shell.fxml"), Texts.bundle());
        Parent root = loader.load();
        controller = loader.getController();

        stage.titleProperty().bind(controller.windowTitleProperty());
        String icon = getClass().getResource("/images/logos/logo-sin-nombre.png").toExternalForm();
        for (int size : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            stage.getIcons().add(new Image(icon, size, size, true, true));
        }

        // La barra personalizada necesita reservar su propia altura dentro de la escena.
        boolean nativeTitleBar = getParameters() != null
                && "native".equals(getParameters().getNamed().get("title-bar"));
        if (nativeTitleBar) {
            root.getStyleClass().add("root");
            ResponsiveLayout.configureWindow(stage, new ConfirmationDialog(root), 0);
        } else {
            stage.initStyle(StageStyle.UNDECORATED);
            FXMLLoader barLoader = new FXMLLoader(getClass().getResource("ui/fxml/window-title-bar.fxml"), Texts.bundle());
            HBox bar = barLoader.load();
            var frame = new BorderPane(root);
            frame.setTop(bar);
            root.getStyleClass().add("root");
            ResponsiveLayout.configureWindow(stage, new ConfirmationDialog(frame), ResponsiveLayout.CAPTION_HEIGHT);
            barLoader.<WindowTitleBarController>getController().attach(stage);
        }
        stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH);
        StudentLocationController.configureBrowser(stage.getScene(), getHostServices()::showDocument);
        stage.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (ConfirmationDialog.dismiss(stage.getScene()) || controller.confirmMagicBeforeClose(stage::close)) event.consume();
        });
        stage.setFullScreenExitHint(Texts.tr("exitFullScreen"));
        controller.installKeyboardNavigation(stage);
        stage.show();
        controller.startMonitoring();
    }

    @Override
    public void stop() {
        try {
            if (controller != null) {
                controller.stopMedia();
                controller.stopMonitoring();
            }
        } finally {
            Thread.currentThread().setUncaughtExceptionHandler(previousHandler);
            AppLog.stop();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
