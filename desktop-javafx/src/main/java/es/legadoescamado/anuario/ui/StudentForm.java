package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.NationalityCatalog;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import es.legadoescamado.anuario.characters.StudentFacts;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.Function;

final class StudentForm extends BorderPane {
    private CharacterProfile original;
    private final TextField name = new TextField();
    private final ComboBox<House> house = new ComboBox<>();
    private final ComboBox<Role> role = new ComboBox<>();
    private final DatePicker birth = new DatePicker();
    private final NationalityPicker nationalities;
    private final SpeciesPicker species;
    private final Label error = new Label();
    private final Button save = button("Guardar miembro", "saveStudent", true);
    private final Button cancel = button("Cancelar", "cancelStudent", false);
    private final VBox fields = new VBox();
    private final Button review = button("Consultar ficha vigente", "reviewMember", false);
    private final Button useVersion = button("Revisar borrador sobre esta versión", "reviewMemberDraft", false);
    private final Label currentValues = new Label();
    private final StudentPortrait portrait;
    private final boolean demo;
    private final Runnable close;
    private String invalidDate;
    private boolean saving, conflict, uncertainCreate;

    StudentForm(CharacterProfile original, boolean demo, BiConsumer<StudentForm, CharacterProfile> submit,
                Function<UUID, CompletionStage<Optional<CharacterProfile>>> fetch, Runnable close) {
        this.original = original;
        this.demo = demo;
        this.close = close;
        setId("studentForm");
        setMinSize(0, 0);
        getStyleClass().add("students-page");
        fields.getStyleClass().addAll("student-form-fields", "student-form-content");
        var title = new Label(original == null ? "Nuevo miembro" : "Editar miembro");
        if (original != null) {
            getStyleClass().add("student-edit-form");
            setMaxHeight(USE_PREF_SIZE);
            StackPane.setAlignment(this, Pos.TOP_LEFT);
            save.setText("Guardar cambios");
        }
        title.getStyleClass().add("page-title");
        name.setId("studentName");
        house.setId("studentHouse");
        house.getItems().setAll(MemberEligibility.houses());
        role.setId("memberRole");
        role.setPromptText("Seleccionar rol");
        role.getItems().setAll(Role.values());
        house.setConverter(new StringConverter<>() {
            @Override public String toString(House value) { return value == null ? "" : value.label(); }
            @Override public House fromString(String text) { return null; }
        });
        nationalities = new NationalityPicker(original == null ? List.of() : original.nacionalidadesConfirmadas());
        species = new SpeciesPicker(original == null ? null : original.especie());
        configureDate();
        if (original != null) {
            name.setText(original.nombre());
            house.setValue(original.casa());
            role.setValue(Role.fromLabel(original.rol()));
            birth.setValue(original.nacimientoConfirmado());
        }
        portrait = original == null ? null : new StudentPortrait("form-portrait");
        if (original != null) {
            showPortrait();
            var header = new HBox(portrait, title);
            header.setAlignment(Pos.CENTER_LEFT);
            header.getStyleClass().add("students-page-controls");
            fields.getChildren().add(header);
        } else fields.getChildren().add(title);
        fields.getChildren().addAll(field("Nombre", name), field("Casa", house), field("Rol", role),
                field("Especie", species, species.comboBox()));
        var clearDate = button("Quitar fecha", "clearBirthDate", false);
        clearDate.setOnAction(event -> {
            birth.setValue(null);
            birth.getEditor().clear();
            invalidDate = null;
        });
        birth.setMaxWidth(Double.MAX_VALUE);
        birth.setMinWidth(0);
        HBox.setHgrow(birth, Priority.ALWAYS);
        var birthRow = new HBox(birth, clearDate);
        birthRow.setAlignment(Pos.CENTER_LEFT);
        birthRow.getStyleClass().add("students-page-controls");
        fields.getChildren().addAll(
                confirmation("Confirmar fecha de nacimiento", birthRow, birth,
                        original == null ? null : original.nacimiento()),
                confirmation("Confirmar nacionalidad", nationalities, nationalities.comboBox(),
                        original == null ? null : original.nacionalidad()));
        var hint = new Label("Los datos confirmados tienen prioridad en la ficha.");
        hint.setWrapText(true);
        hint.getStyleClass().add("students-subtitle");
        fields.getChildren().add(hint);

        var reviewActions = new FlowPane(review, useVersion);
        reviewActions.getStyleClass().add("students-page-controls");
        currentValues.setWrapText(true);
        for (Node node : List.of(review, useVersion, currentValues)) {
            node.managedProperty().bind(node.visibleProperty());
            node.setVisible(false);
        }
        reviewActions.visibleProperty().bind(review.visibleProperty().or(useVersion.visibleProperty()));
        reviewActions.managedProperty().bind(reviewActions.visibleProperty());
        fields.getChildren().addAll(reviewActions, currentValues);
        review.setOnAction(event -> reviewVersion(fetch));
        var fieldArea = new VBox(fields);
        var scroll = new ScrollPane(fieldArea);
        scroll.setFitToWidth(true);
        scroll.setMinHeight(0);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().addAll("anuario-scroll", "student-form-scroll");
        setCenter(scroll);
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var actions = new HBox(cancel, spacer, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.getStyleClass().add("students-footer");
        error.setId("studentFormError");
        error.setWrapText(true);
        error.getStyleClass().add("form-message");
        error.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("offline"), true);
        error.visibleProperty().bind(error.textProperty().isNotEmpty());
        error.managedProperty().bind(error.visibleProperty());
        setBottom(new VBox(error, actions));
        cancel.setOnAction(event -> leave(close));
        save.setOnAction(event -> {
            if (saving || conflict || uncertainCreate) return;
            try {
                CharacterProfile value = value();
                error.setText("");
                Runnable write = () -> {
                    setSaving(true);
                    submit.accept(this, value);
                };
                if (original == null) write.run();
                else {
                    var changes = changes(original, value);
                    if (changes.isEmpty()) error.setText("No hay cambios que guardar.");
                    else ConfirmationDialog.ask(this, new ConfirmationDialog.Spec("Guardar cambios",
                            "Revisa las modificaciones de la ficha.", "save", original, changes,
                            ConfirmationDialog.Kind.NORMAL, "Confirmar cambios"), write);
                }
            } catch (IllegalArgumentException | DateTimeParseException failure) {
                error.setText(failure instanceof DateTimeParseException
                        ? "Introduce una fecha válida en formato dd/MM/yyyy." : failure.getMessage());
            }
        });
    }

    static List<String> changes(CharacterProfile before, CharacterProfile after) {
        var changes = new java.util.ArrayList<String>();
        change(changes, "Nombre", before.nombre(), after.nombre());
        change(changes, "Casa", before.house().label(), after.house().label());
        change(changes, "Rol", before.rol(), after.rol());
        if (!Objects.equals(before.especie(), after.especie())) {
            changes.add("Especie: " + SpeciesCatalog.label(before.especie()) + " → " + SpeciesCatalog.label(after.especie()));
        }
        change(changes, "Fecha de nacimiento", date(before.nacimientoConfirmado()), date(after.nacimientoConfirmado()));
        change(changes, "Nacionalidades", nationalities(before), nationalities(after));
        return changes;
    }

    private static void change(List<String> changes, String field, String before, String after) {
        if (!before.equals(after)) changes.add(field + ": " + before + " → " + after);
    }

    private static String date(LocalDate value) {
        return value == null ? "No registrada" : StudentFacts.DATE.format(value);
    }

    private static String nationalities(CharacterProfile value) {
        return value.nacionalidadesConfirmadas().isEmpty() ? "No registradas"
                : String.join(", ", value.nacionalidadesConfirmadas().stream().map(NationalityCatalog::label).toList());
    }

    private void configureDate() {
        birth.setId("confirmedBirthDate");
        birth.setEditable(true);
        birth.setPromptText("dd/MM/yyyy");
        birth.getEditor().textProperty().addListener((property, before, after) -> {
            if (!after.isBlank()) {
                try {
                    parseDate(after);
                    if (invalidDate != null) error.setText("");
                    invalidDate = null;
                } catch (DateTimeParseException failure) {
                    invalidDate = after;
                }
            } else {
                invalidDate = null;
            }
        });
        birth.setConverter(new StringConverter<>() {
            @Override public String toString(LocalDate date) {
                return date == null ? "" : StudentFacts.DATE.format(date);
            }
            @Override public LocalDate fromString(String text) {
                try {
                    return parseDate(text);
                } catch (DateTimeParseException failure) {
                    return birth.getValue();
                }
            }
        });
    }

    private CharacterProfile value() {
        if (!MemberEligibility.isEligible(name.getText(), house.getValue(), role.getValue())) {
            throw new IllegalArgumentException("Indica el nombre, la casa y el rol del miembro.");
        }
        var date = parseDate(invalidDate == null ? birth.getEditor().getText() : invalidDate);
        String cleanName = MemberEligibility.checkedName(name.getText());
        var selected = nationalities.values();
        String speciesValue = species.valueAgainst(original == null ? null : original.especie());
        return original == null
                ? new CharacterProfile(UUID.randomUUID(), cleanName, house.getValue(), role.getValue().toString(),
                        null, null, null, speciesValue, null, null, null, null, null, List.of(), date, selected)
                : original.withMemberDetails(cleanName, house.getValue(), role.getValue().toString(), date, selected, speciesValue);
    }

    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) return null;
        LocalDate date = LocalDate.parse(text.strip(), StudentFacts.DATE);
        if (date.getYear() < 1 || date.getYear() > 9999) {
            throw new DateTimeParseException("Año fuera de rango", text, 0);
        }
        return date;
    }

    void showSaveFailure(Throwable failure) {
        Throwable cause = ApiFailure.cause(failure);
        uncertainCreate = original == null && cause instanceof ApiClient.OperationTimeout;
        if (cause instanceof ApiFailure.ResponseException response) {
            conflict = original != null && response.failure().status() == 409;
            review.setVisible(conflict);
            String message = conflict
                    ? "Vuelve a consultar la ficha vigente antes de aplicar tus cambios. " : "";
            error.setText(response.failure().diagnostic() + " " + message + "El borrador sigue en el formulario.");
        } else if (cause instanceof IllegalStateException || cause instanceof IllegalArgumentException) {
            error.setText(cause.getMessage() + (uncertainCreate
                    ? " Usa Cancelar para volver al listado y comprobar el alta."
                    : " El borrador sigue en el formulario."));
        } else error.setText("No se pudo guardar el miembro. Los cambios siguen en el formulario.");
        setSaving(false);
    }

    private void reviewVersion(Function<UUID, CompletionStage<Optional<CharacterProfile>>> fetch) {
        setSaving(true);
        useVersion.setVisible(false);
        currentValues.setVisible(true);
        currentValues.setText("Consultando ficha vigente…");
        fetch.apply(original.id()).whenComplete((result, failure) -> javafx.application.Platform.runLater(() -> {
            setSaving(false);
            if (failure != null || result.isEmpty()) {
                var cause = failure == null ? null : ApiFailure.cause(failure);
                currentValues.setText(cause instanceof ApiFailure.ResponseException response
                        ? response.failure().diagnostic() : failure == null ? "El miembro ya no está disponible."
                        : "No se pudo consultar la ficha vigente.");
                return;
            }
            var current = result.orElseThrow();
            currentValues.setText("Ficha vigente\n" + current.nombre() + " · " + current.house().label() + " · "
                    + current.rol() + "\nEspecie: " + SpeciesCatalog.label(current.especie())
                    + "\nFecha de nacimiento: " + date(current.nacimientoConfirmado())
                    + "\nNacionalidades: " + nationalities(current));
            useVersion.setVisible(true);
            useVersion.setOnAction(event -> rebase(current));
        }));
    }

    private void rebase(CharacterProfile current) {
        if (name.getText().strip().equals(original.nombre())) name.setText(current.nombre());
        if (house.getValue() == original.casa()) house.setValue(current.casa());
        if (role.getValue() == Role.fromLabel(original.rol())) role.setValue(Role.fromLabel(current.rol()));
        if (species.matchesOriginal(original.especie())) species.setStored(current.especie());
        var dateText = birth.getEditor().getText().strip();
        var originalDate = original.nacimientoConfirmado();
        if (invalidDate == null && dateText.equals(originalDate == null ? "" : StudentFacts.DATE.format(originalDate))) {
            birth.setValue(current.nacimientoConfirmado());
        }
        if (nationalities.values().equals(original.nacionalidadesConfirmadas())) {
            nationalities.setValues(current.nacionalidadesConfirmadas());
        }
        original = current;
        showPortrait();
        conflict = false;
        review.setVisible(false);
        useVersion.setVisible(false);
        currentValues.setVisible(false);
        error.setText("Revisa el borrador y confirma los cambios al guardar.");
        setSaving(false);
    }

    private void showPortrait() {
        portrait.clear();
        portrait.show(original, StudentPortrait.image(original.fotografia(), 160, demo));
    }

    CharacterProfile original() { return original; }
    boolean uncertainCreate() { return uncertainCreate; }

    void dispose() { if (portrait != null) portrait.clear(); }

    boolean blocksClose() { return saving || dirty(); }

    private boolean dirty() {
        if (original == null) return !name.getText().isBlank() || house.getValue() != null || role.getValue() != null
                || !birth.getEditor().getText().isBlank() || !nationalities.values().isEmpty() || !species.matchesOriginal(null);
        try {
            return !changes(original, value()).isEmpty();
        } catch (IllegalArgumentException | DateTimeParseException invalid) {
            return true;
        }
    }

    void leave(Runnable after) {
        if (saving) return;
        if (!dirty()) after.run();
        else ConfirmationDialog.ask(this, new ConfirmationDialog.Spec("Descartar cambios",
                "El borrador aún no se ha guardado.", "about", original, List.of(),
                ConfirmationDialog.Kind.WARNING, "Descartar cambios"), after);
    }

    void leaveAndClose(Runnable after) {
        leave(() -> {
            close.run();
            after.run();
        });
    }

    void focusName() {
        name.requestFocus();
    }

    private void setSaving(boolean saving) {
        this.saving = saving;
        save.setDisable(saving || conflict || uncertainCreate);
        cancel.setDisable(saving);
        fields.setDisable(saving);
    }

    private static VBox confirmation(String caption, Node content, Node input, String source) {
        var block = field(caption, content, input);
        block.getStyleClass().add("student-confirmation");
        block.setMinWidth(0);
        if (source != null && !source.isBlank()) {
            var suggestion = new Label("Sugerencia de PotterDB: " + source, new Label("ⓘ"));
            suggestion.getStyleClass().add("student-source-suggestion");
            suggestion.setWrapText(true);
            suggestion.setMinWidth(0);
            suggestion.setAlignment(Pos.TOP_LEFT);
            block.getChildren().add(suggestion);
        }
        return block;
    }

    private static VBox field(String caption, Node content) {
        return field(caption, content, content);
    }

    private static VBox field(String caption, Node content, Node input) {
        var label = new Label(caption);
        label.setLabelFor(input);
        return new VBox(label, content);
    }

    private static Button button(String text, String id, boolean primary) {
        var button = new Button(text);
        button.setId(id);
        button.getStyleClass().addAll("students-action", "students-footer-action");
        if (primary) button.getStyleClass().add("students-primary");
        return button;
    }
}
