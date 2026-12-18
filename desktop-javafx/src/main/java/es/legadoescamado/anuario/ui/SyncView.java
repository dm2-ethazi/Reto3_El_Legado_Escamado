package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.Transfers;
import javafx.collections.SetChangeListener;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;

/** Presenta el estado de la sincronización y el resultado de las operaciones por lotes. */
final class SyncView {
    @FXML Button updateYearbook, importPotter;
    @FXML Label availability, outcome;
    @FXML ProgressIndicator spinner;
    @FXML private Label yearbook, status, description, source, results, result, times;
    @FXML private Label records, accepted, rejected, pages;
    @FXML private GridPane metrics;

    void configure(Label connection, Label detail, boolean demo) {
        yearbook.setGraphic(Icons.create("book", "sync-symbol"));
        source.setGraphic(Icons.create("wand", "sync-symbol"));
        results.setGraphic(Icons.create("reports", "sync-symbol"));
        importPotter.setGraphic(Icons.create("sync", "service-icon"));
        updateYearbook.setDisable(demo);
        if (demo) {
            description.setText(tr("demostracion_local_actualizacion_e_importacion_desactivadas"));
            availability.setText(tr("la_sincronizacion_requiere_el_modo_api"));
        }
        status.textProperty().bind(connection.textProperty());
        status.accessibleHelpProperty().bind(detail.textProperty());
        status.setTooltip(new javafx.scene.control.Tooltip());
        status.getTooltip().textProperty().bind(detail.textProperty());
        copyState(connection);
        connection.getPseudoClassStates().addListener((SetChangeListener<PseudoClass>) change -> copyState(connection));
        spinner.managedProperty().bind(spinner.visibleProperty());
        for (Label label : new Label[]{outcome, times}) {
            label.visibleProperty().bind(label.textProperty().isNotEmpty());
            label.managedProperty().bind(label.visibleProperty());
        }
        metrics.managedProperty().bind(metrics.visibleProperty());
        result.visibleProperty().bind(metrics.visibleProperty().or(outcome.textProperty().isEmpty()));
        result.managedProperty().bind(result.visibleProperty());
        availability.setGraphic(Icons.create("about", "sync-hint"));
        updateYearbook.setGraphic(Icons.create("sync", "service-icon"));
        layoutMetrics(4);
        metrics.widthProperty().addListener((p, old, width) ->
                layoutMetrics(width.doubleValue() < 560 ? 2 : 4));
    }

    private void copyState(Label connection) {
        for (var name : new String[]{"online", "warning", "offline"}) {
            var state = PseudoClass.getPseudoClass(name);
            status.pseudoClassStateChanged(state, connection.getPseudoClassStates().contains(state));
        }
    }

    private void layoutMetrics(int columns) {
        if (metrics.getColumnConstraints().size() == columns) return;
        metrics.getColumnConstraints().clear();
        for (int i = 0; i < columns; i++) {
            var column = new ColumnConstraints();
            column.setPercentWidth(100.0 / columns);
            metrics.getColumnConstraints().add(column);
        }
        for (int i = 0; i < metrics.getChildren().size(); i++)
            GridPane.setConstraints(metrics.getChildren().get(i), i % columns, i / columns);
    }

    void clearBatch() {
        metrics.setVisible(false);
        times.setText("");
        outcome.setText("");
        result.setText(tr("aun_no_hay_lotes_en_esta_sesion"));
        if (!result.getStyleClass().contains("sync-empty")) result.getStyleClass().add("sync-empty");
        for (String state : new String[]{"online", "offline", "warning"})
            result.pseudoClassStateChanged(PseudoClass.getPseudoClass(state), false);
    }

    void showBatch(Transfers.Batch batch) {
        metrics.setVisible(true);
        result.getStyleClass().remove("sync-empty");
        records.setText(String.valueOf(batch.registros()));
        accepted.setText(String.valueOf(batch.aceptados()));
        rejected.setText(String.valueOf(batch.rechazados()));
        pages.setText(String.valueOf(batch.paginas()));
        boolean complete = "completado".equals(batch.estado());
        boolean failed = "fallido".equals(batch.estado());
        boolean success = complete && batch.rechazados() == 0;
        result.pseudoClassStateChanged(PseudoClass.getPseudoClass("online"), success);
        result.pseudoClassStateChanged(PseudoClass.getPseudoClass("offline"), failed);
        result.pseudoClassStateChanged(PseudoClass.getPseudoClass("warning"), !failed && !success);
        String message = failed ? tr("importacion_fallida_consulta_el_diagnostico_del_servidor")
                : !complete ? batch.estado() : success ? tr("importacion_completada") : tr("importacion_completada_con_rechazos");
        result.setText(message + tr("ultimo_lote_de_la_sesion") + (batch.secuencia() == null ? batch.id() : batch.secuencia()));
        String elapsed = tr("sin_datos_2");
        try {
            if (batch.iniciado_en() != null && batch.confirmado_en() != null) {
                var time = java.time.Duration.between(java.time.OffsetDateTime.parse(batch.iniciado_en()),
                        java.time.OffsetDateTime.parse(batch.confirmado_en()));
                if (!time.isNegative()) elapsed = time.toMillis() / 1000.0 + " s";
            }
        } catch (java.time.DateTimeException | ArithmeticException ignored) { }
        times.setText(tr("inicio_2") + java.util.Objects.toString(batch.iniciado_en(), "—")
                + tr("fin") + java.util.Objects.toString(batch.confirmado_en(), "—") + tr("duracion") + elapsed);
    }
}
