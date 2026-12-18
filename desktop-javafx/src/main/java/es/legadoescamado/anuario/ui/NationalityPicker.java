package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.NationalityCatalog;
import es.legadoescamado.anuario.characters.NationalityCatalog.Entry;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.List;

/** Filtra las opciones según el texto escrito y reúne las nacionalidades seleccionadas en el formulario. */
final class NationalityPicker extends VBox {
    private final Entry UNSPECIFIED = new Entry("", "Unspecified", tr("no_especificada"));
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final ComboBox<Entry> options = new ComboBox<>();
    private final TextField search = options.getEditor();
    private final FlowPane tags = new FlowPane();
    private final Button clear = new Button(tr("limpiar_seleccion"));
    private boolean resettingEditor;

    NationalityPicker(List<String> initial) {
        selected.addAll(initial);
        getStyleClass().add("nationality-picker");
        search.setAccessibleText(tr("buscar_nacionalidad"));
        options.setId("nationalityOptions");
        options.getStyleClass().add("nationality-options");
        options.setAccessibleText(tr("buscar_nacionalidad"));
        AccessibilitySupport.describe(options, tr("opcional_busca_y_selecciona_una_nacionalidad_despues"));
        AccessibilitySupport.describe(search, options.getAccessibleHelp());
        options.setPromptText(tr("buscar_nacionalidad_2"));
        options.setEditable(true);
        options.setMinWidth(0);
        options.setMaxWidth(Double.MAX_VALUE);
        ResponsiveLayout.stylePopup(options);
        options.setConverter(new StringConverter<>() {
            @Override public String toString(Entry value) {
                return value == null ? "" : value.displayLabel();
            }

            @Override public Entry fromString(String text) {
                return options.getItems().stream()
                        .filter(entry -> entry.displayLabel().equalsIgnoreCase(text) || entry.matchesExactly(text))
                        .findFirst().orElse(null);
            }
        });
        Button add = action(tr("anadir"), "addNationality");
        add.setAccessibleText(tr("anadir_nacionalidad_seleccionada"));
        clear.setAccessibleText(tr("quitar_todas_las_nacionalidades"));
        // Reserva el ancho del texto y los márgenes definidos por CSS antes de repartir el espacio restante.
        add.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        add.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox.setHgrow(add, Priority.NEVER);
        clear.setId("clearNationalities");
        clear.getStyleClass().add("students-action");
        HBox.setHgrow(options, Priority.ALWAYS);
        var row = new HBox(options, add);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("students-page-controls");
        tags.getStyleClass().add("nationality-tags");
        search.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && !options.isShowing()) options.show();
        });
        addEventFilter(KeyEvent.KEY_PRESSED, this::navigateOptions);
        search.textProperty().addListener((property, before, after) -> filterEditor(after));
        add.disableProperty().bind(options.valueProperty().isNull());
        add.setOnAction(event -> {
            Entry value = options.getValue();
            if (value == null) return;
            if (value == UNSPECIFIED) selected.clear();
            else if (selected.stream().noneMatch(stored -> NationalityCatalog.matches(stored, value))) {
                selected.add(value.id());
            }
            options.hide();
            refresh();
            options.requestFocus();
        });
        clear.setOnAction(event -> {
            selected.clear();
            refresh();
            options.requestFocus();
        });
        clear.visibleProperty().bind(tags.visibleProperty());
        clear.managedProperty().bind(clear.visibleProperty());
        tags.managedProperty().bind(tags.visibleProperty());
        getChildren().addAll(row, tags, clear);
        refresh();
    }

    void setValues(List<String> values) {
        selected.clear();
        selected.addAll(values);
        refresh();
    }

    private static Button action(String text, String id) {
        var button = new Button(text);
        button.setId(id);
        button.getStyleClass().add("students-action");
        return button;
    }

    ComboBox<Entry> comboBox() { return options; }

    List<String> values() { return List.copyOf(selected); }

    private void navigateOptions(KeyEvent event) {
        if (!options.isShowing() || options.getItems().isEmpty()
                || event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
        var selection = options.getSelectionModel();
        switch (event.getCode()) {
            case DOWN -> selection.select(Math.min(selection.getSelectedIndex() + 1,
                    options.getItems().size() - 1));
            case UP -> {
                if (selection.isEmpty()) selection.selectLast();
                else selection.selectPrevious();
            }
            case ENTER -> {
                if (selection.isEmpty() && options.getItems().size() == 1) selection.selectFirst();
                if (selection.isEmpty()) return;
                options.hide();
            }
            default -> { return; }
        }
        event.consume();
    }

    private void filterEditor(String query) {
        if (resettingEditor || (options.getValue() != null && options.getValue().displayLabel().equals(query))) return;
        // Al borrar la selección, JavaFX puede cambiar también el texto del editor.
        int caret = search.getCaretPosition();
        updateOptions(query);
        search.positionCaret(caret);
        if (options.isFocused() || search.isFocused()) options.show();
    }

    private void updateOptions(String query) {
        resettingEditor = true;
        options.getSelectionModel().clearSelection();
        options.setValue(null);
        var matches = new ArrayList<>(NationalityCatalog.search(query));
        matches.removeIf(entry -> selected.stream().anyMatch(stored -> NationalityCatalog.matches(stored, entry)));
        if (UNSPECIFIED.matches(query)) matches.add(UNSPECIFIED);
        if (!options.getItems().equals(matches)) options.getItems().setAll(matches);
        if (!query.equals(search.getText())) search.setText(query);
        resettingEditor = false;
    }

    private void refresh() {
        tags.getChildren().clear();
        for (String id : selected) {
            String label = NationalityCatalog.label(id);
            var remove = action(label + "  ×", "removeNationality-" + id);
            remove.setAccessibleText(tr("quitar_nacionalidad") + label);
            AccessibilitySupport.describe(remove, tr("elimina_esta_nacionalidad_de_la_seleccion_del"));
            remove.setOnAction(event -> {
                selected.remove(id);
                refresh();
                options.requestFocus();
            });
            tags.getChildren().add(remove);
        }
        tags.setVisible(!selected.isEmpty());
        updateOptions("");
    }
}
