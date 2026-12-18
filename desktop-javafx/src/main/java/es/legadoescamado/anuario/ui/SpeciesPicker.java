package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.SpeciesCatalog.Entry;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.Objects;

/** Gestiona la especie de la ficha y conserva el valor original mientras el usuario no lo cambie. */
final class SpeciesPicker extends VBox {
    private final ComboBox<Entry> options = new ComboBox<>();
    private final TextField search = options.getEditor();
    private final TextField custom = new TextField();
    private final VBox customField;
    private Entry selected;
    private boolean updatingOptions, searching;

    static String display(String value) {
        var entry = SpeciesCatalog.forValue(value);
        return entry.equals(SpeciesCatalog.OTHER) ? value : optionLabel(entry);
    }

    static String optionLabel(Entry entry) {
        if (SpeciesCatalog.UNSPECIFIED.equals(entry)) return tr("no_especificada");
        if (SpeciesCatalog.OTHER.equals(entry)) return tr("otherSpecies");
        return entry.displayLabel();
    }

    SpeciesPicker(String stored) {
        getStyleClass().add("species-picker");
        setMinWidth(0);
        options.setId("memberSpecies");
        options.getStyleClass().add("species-options");
        options.setAccessibleText(tr("especie"));
        search.setAccessibleText(tr("buscar_especie"));
        AccessibilitySupport.describe(options, tr("opcional_busca_y_selecciona_una_especie_elige"));
        AccessibilitySupport.describe(search, options.getAccessibleHelp());
        options.setEditable(true);
        options.setMinWidth(0);
        options.setMaxWidth(Double.MAX_VALUE);
        options.setVisibleRowCount(9);
        options.setConverter(new StringConverter<>() {
            @Override public String toString(Entry value) { return value == null ? "" : optionLabel(value); }
            @Override public Entry fromString(String text) { return selected; }
        });
        options.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                setText(empty || entry == null ? null : optionLabel(entry));
                setWrapText(true);
            }
        });
        ResponsiveLayout.stylePopup(options);

        custom.setId("customSpecies");
        custom.setPromptText(tr("introduce_la_especie_del_miembro"));
        var caption = new Label(tr("especificar_especie"));
        AccessibilitySupport.field(caption, custom, tr("obligatorio_si_eliges_otra_escribe_la_especie"));
        custom.textProperty().addListener((p, o, n) -> AccessibilitySupport.error(custom, null));
        customField = new VBox(caption, custom);
        customField.managedProperty().bind(customField.visibleProperty());
        getChildren().addAll(options, customField);

        setStored(stored);
        options.valueProperty().addListener((property, before, after) -> {
            if (!updatingOptions && after != null) select(after);
        });
        options.setOnHidden(event -> restoreOptions());
        search.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && !options.isShowing()) options.show();
        });
        search.textProperty().addListener((property, before, after) -> filterEditor(after));
        options.addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
    }

    Node invalidField() {
        if (!customField.isVisible()) return null;
        String value = custom.getText().strip();
        return value.isEmpty() || value.codePointCount(0, value.length()) > 60 ? custom : null;
    }

    ComboBox<Entry> comboBox() { return options; }

    void setStored(String stored) {
        select(SpeciesCatalog.forValue(stored));
        custom.setText(selected.equals(SpeciesCatalog.OTHER) ? stored : "");
        restoreOptions();
    }

    boolean matchesOriginal(String original) {
        return selected.equals(SpeciesCatalog.forValue(original))
                && (!selected.equals(SpeciesCatalog.OTHER) || Objects.equals(custom.getText(), original));
    }

    String valueAgainst(String original) {
        if (matchesOriginal(original)) return original;
        if (selected.equals(SpeciesCatalog.OTHER)) return SpeciesCatalog.customValue(custom.getText());
        return selected.english();
    }

    private void select(Entry entry) {
        selected = entry;
        customField.setVisible(entry.equals(SpeciesCatalog.OTHER));
    }

    private void filterEditor(String text) {
        if (updatingOptions || text.equals(optionLabel(selected))
                || options.getValue() != null && text.equals(optionLabel(options.getValue()))) return;
        int caret = search.getCaretPosition();
        searching = true;
        updateOptions(text, text);
        search.positionCaret(caret);
        if (options.isFocused() || search.isFocused()) options.show();
        if (popup() != null) popup().getFocusModel().focus(-1);
    }

    private void restoreOptions() {
        searching = false;
        updateOptions("", optionLabel(selected));
    }

    private void updateOptions(String query, String editorText) {
        updatingOptions = true;
        options.getItems().setAll(SpeciesCatalog.options(query));
        options.getSelectionModel().select(selected);
        search.setText(editorText);
        updatingOptions = false;
    }

    private ListView<?> popup() {
        return options.getSkin() instanceof ComboBoxListViewSkin<?> skin
                && skin.getPopupContent() instanceof ListView<?> list ? list : null;
    }

    private void navigate(KeyEvent event) {
        if (event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
        switch (event.getCode()) {
            case DOWN, UP -> {
                if (!options.isShowing()) options.show();
                var list = popup();
                if (list == null) return;
                int last = options.getItems().size() - 1;
                int index = list.getFocusModel().getFocusedIndex();
                int next = event.getCode() == javafx.scene.input.KeyCode.DOWN
                        ? Math.min(last, index + 1) : index == -1 ? last : Math.max(0, index - 1);
                list.getFocusModel().focus(next);
                list.scrollTo(next);
            }
            case ENTER -> {
                if (!options.isShowing()) return;
                var list = popup();
                int index = list == null ? -1 : list.getFocusModel().getFocusedIndex();
                if (index < 0 && searching && options.getItems().size() == 3) index = 0;
                if (index >= 0) {
                    options.setValue(options.getItems().get(index));
                    options.hide();
                }
            }
            case ESCAPE -> {
                if (!options.isShowing()) return;
                options.hide();
            }
            case TAB -> {
                if (options.isShowing()) options.hide();
                return;
            }
            default -> { return; }
        }
        event.consume();
    }
}
