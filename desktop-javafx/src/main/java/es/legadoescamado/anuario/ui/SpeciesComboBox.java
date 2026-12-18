package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.SpeciesCatalog.Entry;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Permite filtrar las especies con el teclado y mantiene la selección al actualizar las sugerencias. */
final class SpeciesComboBox extends ComboBox<Entry> {
    private final TextField search = getEditor();
    private final ReadOnlyObjectWrapper<Entry> choice = new ReadOnlyObjectWrapper<>();
    private final Function<String, List<Entry>> options;
    private final Predicate<Entry> available;
    private boolean updatingOptions, searching, navigated;

    SpeciesComboBox(Function<String, List<Entry>> options, Predicate<Entry> available) {
        this.options = options;
        this.available = available;
        getStyleClass().add("species-options");
        search.setAccessibleText(tr("buscar_especie"));
        search.accessibleHelpProperty().bind(accessibleHelpProperty());
        setEditable(true);
        setMinWidth(0);
        setVisibleRowCount(9);
        setConverter(new StringConverter<>() {
            @Override public String toString(Entry value) { return value == null ? "" : SpeciesPicker.optionLabel(value); }
            @Override public Entry fromString(String text) { return choice.get(); }
        });
        setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                boolean disabled = !empty && entry != null && !available.test(entry);
                setText(empty || entry == null ? null : SpeciesPicker.optionLabel(entry) + (disabled ? tr("no_disponible_3") : ""));
                setDisable(disabled);
                setWrapText(true);
            }
        });
        ResponsiveLayout.stylePopup(this);
        skinProperty().addListener((property, before, skin) -> {
            if (skin instanceof ComboBoxListViewSkin<?> listSkin) {
                listSkin.getPopupContent().addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
            }
        });
        valueProperty().addListener((property, before, after) -> {
            if (updatingOptions || after == null) return;
            if (available.test(after)) choice.set(after);
            else restoreOptions();
        });
        setOnHidden(event -> restoreOptions());
        search.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && !isShowing()) show();
        });
        search.textProperty().addListener((property, before, after) -> filterEditor(after));
        addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
        search.addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
    }

    ReadOnlyObjectProperty<Entry> choiceProperty() { return choice.getReadOnlyProperty(); }

    Entry choice() { return choice.get(); }

    void choose(Entry entry) {
        if (!available.test(entry)) return;
        choice.set(entry);
        restoreOptions();
    }

    private void filterEditor(String text) {
        if (updatingOptions || text.equals(SpeciesPicker.optionLabel(choice.get()))
                || getValue() != null && text.equals(SpeciesPicker.optionLabel(getValue()))) return;
        int caret = search.getCaretPosition();
        searching = true;
        navigated = false;
        updateOptions(text, text);
        search.positionCaret(caret);
        if (isFocused() || search.isFocused()) show();
        var list = popup();
        if (list != null) list.getFocusModel().focus(-1);
    }

    private void restoreOptions() {
        searching = false;
        navigated = false;
        updateOptions("", choice.get() == null ? "" : SpeciesPicker.optionLabel(choice.get()));
    }

    private void updateOptions(String query, String editorText) {
        updatingOptions = true;
        getItems().setAll(options.apply(query));
        getSelectionModel().select(choice.get());
        search.setText(editorText);
        updatingOptions = false;
    }

    private ListView<?> popup() {
        return getSkin() instanceof ComboBoxListViewSkin<?> skin
                && skin.getPopupContent() instanceof ListView<?> list ? list : null;
    }

    private void navigate(KeyEvent event) {
        if (event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
        switch (event.getCode()) {
            case DOWN, UP -> moveFocus(event.getCode() == KeyCode.DOWN ? 1 : -1);
            case ENTER -> {
                if (!isShowing()) return;
                Entry entry = keyboardChoice();
                if (entry != null) {
                    setValue(entry);
                    hide();
                }
            }
            case ESCAPE -> {
                if (!isShowing()) return;
                hide();
            }
            case TAB -> {
                if (isShowing()) hide();
                return;
            }
            default -> { return; }
        }
        event.consume();
    }

    private Entry keyboardChoice() {
        if (searching && !navigated) {
            var matches = getItems().stream().filter(entry -> entry.english() != null && available.test(entry)).toList();
            return matches.size() == 1 ? matches.getFirst() : null;
        }
        var list = popup();
        int index = list == null ? -1 : list.getFocusModel().getFocusedIndex();
        return index >= 0 && available.test(getItems().get(index)) ? getItems().get(index) : null;
    }

    private void moveFocus(int direction) {
        if (!isShowing()) show();
        var list = popup();
        if (list == null) return;
        int index = list.getFocusModel().getFocusedIndex();
        if (index < 0 && direction < 0) index = getItems().size();
        for (int next = index + direction; next >= 0 && next < getItems().size(); next += direction) {
            if (available.test(getItems().get(next))) {
                navigated = true;
                list.getFocusModel().focus(next);
                list.scrollTo(next);
                return;
            }
        }
    }
}
