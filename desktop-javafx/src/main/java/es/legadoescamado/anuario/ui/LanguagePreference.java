package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.config.Texts;
import es.legadoescamado.anuario.config.Texts.Language;
import javafx.scene.control.ComboBox;

import static es.legadoescamado.anuario.config.Texts.tr;

final class LanguagePreference {
    private final Runnable refresh;
    private Language selected = Texts.activeLanguage();

    LanguagePreference(Runnable refresh) {
        this.refresh = refresh;
    }

    void connect(ComboBox<Language> language) {
        language.getItems().setAll(Language.values());
        language.setValue(selected);
        language.setAccessibleText(tr("language"));
        ResponsiveLayout.stylePopup(language);
        language.valueProperty().addListener((property, previous, next) -> {
            if (next == null || next == selected) return;
            selected = next;
            Texts.activate(next);
            refresh.run();
        });
    }
}
