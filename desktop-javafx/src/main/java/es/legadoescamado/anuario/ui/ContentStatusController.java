package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.api.ApiFailure.ServiceIssue;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;

public final class ContentStatusController {
    @FXML private ScrollPane root;
    @FXML private Label title, message, technicalDetail, reference;
    @FXML private StackPane warning;
    @FXML private ProgressIndicator progress;
    @FXML private Button retry;

    @FXML
    private void initialize() {
        warning.getChildren().add(Icons.create("warning", "content-status-warning"));
        retry.setGraphic(Icons.create("sync", "students-action-icon"));
        root.managedProperty().bind(root.visibleProperty());
        message.visibleProperty().bind(message.textProperty().isNotEmpty());
        technicalDetail.visibleProperty().bind(technicalDetail.textProperty().isNotEmpty());
        reference.visibleProperty().bind(reference.textProperty().isNotEmpty());
        for (var node : new Node[]{warning, progress, message, technicalDetail, reference, retry}) {
            node.managedProperty().bind(node.visibleProperty());
        }
    }

    void showLoading(String title) {
        setContent(title, "", "", "");
        warning.setVisible(false);
        progress.setVisible(true);
        retry.setVisible(false);
        retry.setDisable(true);
        retry.setOnAction(null);
    }

    void showError(String title, String message, String detail, String requestId, Runnable reload) {
        showError(title, message, detail, requestId, "Reintentar", reload);
    }

    void showUnavailable(ServiceIssue issue, Runnable reload) {
        showError("Servicio no disponible",
                "En estos momentos no es posible acceder al servicio del Anuario Digital. Inténtalo de nuevo más tarde",
                issue.detail(), issue.requestId(), "Reintentar conexión", reload);
    }

    private void showError(String title, String message, String detail, String requestId, String retryLabel,
                           Runnable reload) {
        setContent(title, message, detail, requestId);
        warning.setVisible(true);
        progress.setVisible(false);
        retry.setText(retryLabel);
        retry.setOnAction(event -> reload.run());
        retry.setDisable(false);
        retry.setVisible(true);
        retry.requestFocus();
    }

    private void setContent(String title, String message, String detail, String requestId) {
        this.title.setText(title);
        this.message.setText(message);
        technicalDetail.setText(detail);
        reference.setText(requestId == null || requestId.isBlank() ? "" : "Referencia de petición: " + requestId);
        root.setVisible(true);
        root.setVvalue(0);
    }

    void hide() {
        root.setVisible(false);
        progress.setVisible(false);
        retry.setOnAction(null);
    }
}
