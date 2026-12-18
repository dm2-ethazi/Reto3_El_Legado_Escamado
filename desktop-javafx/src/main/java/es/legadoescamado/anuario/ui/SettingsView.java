package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.config.Texts;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiClient;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/** Presenta los ajustes de conexión y el resultado de comprobar la dirección del servicio. */
final class SettingsView {
    @FXML TextField apiUrl;
    @FXML private javafx.scene.control.ComboBox<Texts.Language> language;
    @FXML private Label languageLabel;
    private final LanguagePreference preference;

    SettingsView(LanguagePreference preference) {
        this.preference = preference;
    }

    @FXML Button testApiConnection, saveApiSettings, restoreApiSettings;
    @FXML Label feedback, apiSettingsResult;
    @FXML private Label heading, stateHeading, caption, badge, active, date, preview;

    @FXML private void initialize() {
        languageLabel.setGraphic(Icons.create("language", "sync-symbol"));
        languageLabel.setLabelFor(language);
        preference.connect(language);
        AccessibilitySupport.field(caption, apiUrl, tr("introduce_la_url_http_o_https_de"));
        heading.setGraphic(Icons.create("settings", "sync-symbol"));
        stateHeading.setGraphic(Icons.create("about", "sync-symbol"));
        testApiConnection.setGraphic(Icons.create("check", "service-icon"));
        saveApiSettings.setGraphic(Icons.create("save", "service-icon"));
        restoreApiSettings.setGraphic(Icons.create("video-restart", "service-icon"));
        for (Label label : new Label[]{feedback, preview, apiSettingsResult}) {
            label.visibleProperty().bind(label.textProperty().isNotEmpty());
            label.managedProperty().bind(label.visibleProperty());
        }
    }

    void checking(String current, String address) {
        showStatus(current, address, null, null);
        badge.setText(tr("comprobando"));
        apiSettingsResult.setText(tr("comprobando_conexion"));
    }

    void showStatus(String current, String address, ApiClient.HealthCheck result, Instant checked) {
        active.setText(current);
        preview.setText(current.equals(address) ? "" : tr("prueba_sin_guardar") + address);
        date.setText(checked == null ? tr("sin_comprobar") : DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm:ss")
                .withZone(ZoneId.systemDefault()).format(checked));
        var state = result == null ? null : result.state();
        boolean offline = state == ApiClient.State.DISCONNECTED || state == ApiClient.State.ERROR;
        badge.pseudoClassStateChanged(PseudoClass.getPseudoClass("online"), state == ApiClient.State.AVAILABLE);
        badge.pseudoClassStateChanged(PseudoClass.getPseudoClass("warning"), state == ApiClient.State.DEGRADED);
        badge.pseudoClassStateChanged(PseudoClass.getPseudoClass("offline"), offline);
        apiSettingsResult.pseudoClassStateChanged(PseudoClass.getPseudoClass("offline"), offline);
        badge.setText(result == null ? tr("sin_datos") : result.label());
        if (result == null) apiSettingsResult.setText("");
    }
}
