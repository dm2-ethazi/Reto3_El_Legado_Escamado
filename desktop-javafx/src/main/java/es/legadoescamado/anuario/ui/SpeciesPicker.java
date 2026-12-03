package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.SpeciesCatalog.Entry;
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

final class SpeciesPicker extends VBox {
    private final ComboBox<Entry> options = new ComboBox<>();
    private final TextField search = options.getEditor();
    private final TextField custom = new TextField();
    private final VBox customField;
    private Entry selected;
    private boolean updatingOptions, searching;

    SpeciesPicker(String stored) {
        getStyleClass().add("species-picker");
        setMinWidth(0);
        options.setId("memberSpecies");
        options.getStyleClass().add("species-options");
        options.setAccessibleText("Especie");
        search.setAccessibleText("Buscar especie");
        options.setEditable(true);
        options.setMinWidth(0);
        options.setMaxWidth(Double.MAX_VALUE);
        options.setVisibleRowCount(9);
        options.setConverter(new StringConverter<>() {
            @Override public String toString(Entry value) { return value == null ? "" : value.label(); }
            @Override public Entry fromString(String text) { return selected; }
        });
        options.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                setText(empty || entry == null ? null : entry.label());
                setWrapText(true);
            }
        });
        options.skinProperty().addListener((property, before, skin) -> {
            if (skin instanceof ComboBoxListViewSkin<?> listSkin) {
                listSkin.getPopupContent().getStyleClass().add("anuario-scroll");
            }
        });

        custom.setId("customSpecies");
        custom.setPromptText("Introduce la especie del miembro...");
        var caption = new Label("Especificar especie");
        caption.setLabelFor(custom);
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
        if (updatingOptions || text.equals(selected.label())
                || options.getValue() != null && text.equals(options.getValue().label())) return;
        int caret = search.getCaretPosition();
        searching = true;
        updateOptions(text, text);
        search.positionCaret(caret);
        if (options.isFocused() || search.isFocused()) options.show();
        if (popup() != null) popup().getFocusModel().focus(-1);
    }

    private void restoreOptions() {
        searching = false;
        updateOptions("", selected.label());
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
