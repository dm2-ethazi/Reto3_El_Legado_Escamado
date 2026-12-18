package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.NationalityCatalog;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import es.legadoescamado.anuario.characters.StudentFacts;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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

/** Recoge y valida los datos personales, resume los cambios y permite revisar conflictos de versión. */
final class StudentForm extends BorderPane {
    private final String FUTURE_BIRTH_DATE = tr("la_fecha_de_nacimiento_no_puede_ser");
    private CharacterProfile original;
    private final TextField name = new TextField();
    private final ComboBox<House> house = new ComboBox<>();
    private final ComboBox<Role> role = new ComboBox<>();
    private final DatePicker birth = new DatePicker();
    private final ComboBox<GenderCatalog.Option> gender = new ComboBox<>();
    private final TextArea description = new TextArea();
    private final NationalityPicker nationalities;
    private final SpeciesPicker species;
    private final Label error = new Label();
    private final Button save = button(tr("guardar_miembro"), "saveStudent", true);
    private final Button cancel = button(tr("cancelar"), "cancelStudent", false);
    private final VBox fields = new VBox();
    private final Button review = button(tr("consultar_ficha_vigente"), "reviewMember", false);
    private final Button useVersion = button(tr("revisar_borrador_sobre_esta_version"), "reviewMemberDraft", false);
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
        var title = new Label(original == null ? tr("nuevo_miembro") : tr("editar_miembro"));
        if (original != null) {
            getStyleClass().add("student-edit-form");
            setMaxHeight(USE_PREF_SIZE);
            StackPane.setAlignment(this, Pos.TOP_CENTER);
            save.setText(tr("guardar_cambios"));
        }
        title.getStyleClass().add("page-title");
        name.setId("studentName");
        house.setId("studentHouse");
        house.getItems().setAll(MemberEligibility.houses());
        role.setId("memberRole");
        role.setPromptText(tr("seleccionar_rol"));
        role.getItems().setAll(Role.values());
        role.setConverter(new StringConverter<>() {
            @Override public String toString(Role value) { return value == null ? "" : value.displayLabel(); }
            @Override public Role fromString(String value) { return Role.fromDisplayLabel(value); }
        });
        house.setConverter(new StringConverter<>() {
            @Override public String toString(House value) { return value == null ? "" : value.label(); }
            @Override public House fromString(String text) { return null; }
        });
        nationalities = new NationalityPicker(original == null ? List.of() : original.nacionalidadesConfirmadas());
        species = new SpeciesPicker(original == null ? null : original.especie());
        configureDate();
        gender.setId("studentGender");
        gender.setMaxWidth(Double.MAX_VALUE);
        gender.setMinWidth(0);
        setGender(original == null ? null : original.genero());
        description.setId("studentDescription");
        description.setPromptText(tr("descripcion_breve_opcional"));
        description.setPrefRowCount(4);
        description.getStyleClass().addAll("member-description", "anuario-scroll");
        description.setWrapText(true);
        description.setMinWidth(0);
        description.setMaxWidth(Double.MAX_VALUE);
        if (original != null) {
            name.setText(original.nombre());
            house.setValue(original.casa());
            role.setValue(Role.fromLabel(original.rol()));
            birth.setValue(original.nacimientoConfirmado());
            description.setText(original.descripcion());
        }
        portrait = original == null ? null : new StudentPortrait("form-portrait");
        if (original != null) {
            showPortrait();
            var subtitle = new Label(tr("modifica_los_datos_personales_del_miembro"));
            subtitle.setWrapText(true);
            subtitle.getStyleClass().add("students-subtitle");
            var heading = new VBox(title, subtitle);
            heading.setMinWidth(0);
            var header = new HBox(portrait, heading);
            header.setAlignment(Pos.CENTER_LEFT);
            header.getStyleClass().add("member-form-heading");
            fields.getChildren().add(header);
        } else fields.getChildren().add(title);
        for (var input : List.of(house, role, gender)) {
            input.setMinWidth(0);
            input.setMaxWidth(Double.MAX_VALUE);
            ResponsiveLayout.stylePopup(input);
        }
        var clearDate = button(tr("quitar_fecha"), "clearBirthDate", false);
        clearDate.getStyleClass().remove("students-footer-action");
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
        var grid = new GridPane();
        grid.setId("memberFieldGrid");
        grid.getStyleClass().add("member-field-grid");
        var entries = List.of(field(tr("nombre_completo"), name), field(tr("casa"), house), field(tr("rol"), role),
                field(tr("especie"), species, species.comboBox()), field(tr("genero"), gender),
                confirmation(tr("confirmar_fecha_de_nacimiento"), birthRow, birth, original == null ? null : original.nacimiento()),
                confirmation(tr("confirmar_nacionalidad"), nationalities, nationalities.comboBox(),
                        original == null ? null : original.nacionalidad()),
                field(tr("descripcion_breve"), description));
        grid.getChildren().addAll(entries);
        AccessibilitySupport.describe(name, tr("obligatorio_nombre_completo_hasta_160_caracteres"));
        AccessibilitySupport.describe(house, tr("obligatorio_selecciona_una_de_las_cuatro_casas"));
        AccessibilitySupport.describe(role, tr("obligatorio_selecciona_el_rol_dentro_de_hogwarts"));
        AccessibilitySupport.describe(gender, tr("opcional_selecciona_el_genero_registrado_o_no"));
        AccessibilitySupport.describe(birth, tr("opcional_formato_dd_mm_yyyy_no_se"));
        birth.getEditor().setAccessibleText(tr("fecha_de_nacimiento_confirmada"));
        AccessibilitySupport.describe(birth.getEditor(), birth.getAccessibleHelp());
        AccessibilitySupport.describe(description, tr("opcional_descripcion_breve_del_miembro"));
        name.textProperty().addListener((p, o, n) -> AccessibilitySupport.error(name, null));
        house.valueProperty().addListener((p, o, n) -> AccessibilitySupport.error(house, null));
        role.valueProperty().addListener((p, o, n) -> AccessibilitySupport.error(role, null));
        birth.getEditor().textProperty().addListener((p, o, n) -> {
            AccessibilitySupport.error(birth, null);
            AccessibilitySupport.error(birth.getEditor(), null);
        });
        AccessibilitySupport.describe(clearDate, tr("quita_la_fecha_de_nacimiento_confirmada"));
        var formScale = ResponsiveLayout.scale(this);
        Runnable reflow = () -> arrangeFields(grid, entries, fields.getWidth() >= 620 * formScale.get());
        fields.widthProperty().addListener(observable -> reflow.run());
        formScale.addListener(observable -> reflow.run());
        reflow.run();
        var hint = new Label(tr("los_datos_confirmados_tienen_prioridad_en_la"));
        hint.setWrapText(true);
        hint.getStyleClass().add("students-subtitle");
        fields.getChildren().addAll(grid, hint);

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
        fieldArea.setAlignment(Pos.TOP_CENTER);
        var scroll = new ScrollPane(fieldArea);
        scroll.setFitToWidth(true);
        scroll.setMinHeight(0);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().addAll("anuario-scroll", "student-form-scroll");
        setCenter(scroll);
        var actions = new HBox(cancel, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.getStyleClass().addAll("students-footer", "member-form-actions");
        error.setId("studentFormError");
        error.setWrapText(true);
        error.getStyleClass().add("form-message");
        error.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("offline"), true);
        error.visibleProperty().bind(error.textProperty().isNotEmpty());
        error.managedProperty().bind(error.visibleProperty());
        save.accessibleHelpProperty().bind(javafx.beans.binding.Bindings.when(error.textProperty().isEmpty())
                .then(tr("guarda_el_formulario_tras_validar_todos_los")).otherwise(error.textProperty()));
        var footer = new VBox(error, actions);
        footer.getStyleClass().add("student-form-content");
        BorderPane.setAlignment(footer, Pos.CENTER);
        setBottom(footer);
        cancel.setOnAction(event -> leave(close));
        save.setOnAction(event -> {
            if (saving || conflict || uncertainCreate) return;
            if (hasFutureBirthDate()) {
                showFutureBirthDate();
                return;
            }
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
                    if (changes.isEmpty()) error.setText(tr("no_hay_cambios_que_guardar"));
                    else ConfirmationDialog.ask(this, new ConfirmationDialog.Spec(tr("guardar_cambios"),
                            tr("revisa_las_modificaciones_de_la_ficha"), "save", original, changes,
                            ConfirmationDialog.Kind.NORMAL, tr("confirmar_cambios")), write);
                }
            } catch (IllegalArgumentException | DateTimeParseException failure) {
                String message = failure instanceof DateTimeParseException
                        ? tr("introduce_una_fecha_valida_en_formato_dd") : failure.getMessage();
                error.setText(message);
                Node invalid = failure instanceof DateTimeParseException ? birth : invalidRequiredField();
                if (invalid == null) invalid = species.invalidField();
                if (invalid != null) {
                    AccessibilitySupport.error(invalid, message);
                    if (invalid == birth) AccessibilitySupport.error(birth.getEditor(), message);
                    invalid.requestFocus();
                } else {
                    error.requestFocus();
                }
            }
        });
    }

    static List<String> changes(CharacterProfile before, CharacterProfile after) {
        var changes = new java.util.ArrayList<String>();
        change(changes, tr("nombre"), before.nombre(), after.nombre());
        change(changes, tr("casa"), before.house().label(), after.house().label());
        change(changes, tr("rol"), before.rol(), after.rol());
        if (!Objects.equals(before.especie(), after.especie())) {
            changes.add(tr("especie_2") + SpeciesPicker.display(before.especie()) + " → " + SpeciesPicker.display(after.especie()));
        }
        if (!Objects.equals(before.nacimientoConfirmado(), after.nacimientoConfirmado())) {
            String previous = before.remoteVersion() != null && before.nacimientoConfirmado() == null
                    && before.nacimiento() != null ? before.nacimiento() + tr("sin_confirmar")
                    : date(before.nacimientoConfirmado());
            change(changes, tr("fecha_de_nacimiento"), previous, date(after.nacimientoConfirmado()));
        }
        change(changes, tr("nacionalidades"), nationalities(before), nationalities(after));
        if (!Objects.equals(before.genero(), after.genero())) {
            changes.add(tr("genero_2") + GenderCatalog.label(before.genero()) + " → " + GenderCatalog.label(after.genero()));
        }
        if (!Objects.equals(before.descripcion(), after.descripcion())) {
            changes.add(tr("descripcion_breve_2") + StudentDetailController.display(before.descripcion()) + " → "
                    + StudentDetailController.display(after.descripcion()));
        }
        return changes;
    }

    private static void change(List<String> changes, String field, String before, String after) {
        if (!before.equals(after)) changes.add(field + ": " + before + " → " + after);
    }

    private void setGender(String stored) {
        gender.getItems().setAll(GenderCatalog.options(stored));
        gender.setValue(new GenderCatalog.Option(stored, GenderCatalog.label(stored)));
    }

    private String editedGender() {
        return gender.getValue() == null ? null : gender.getValue().value();
    }

    private String editedDescription() {
        String text = Objects.toString(description.getText(), "");
        if (original != null && text.equals(Objects.toString(original.descripcion(), ""))) {
            return original.descripcion();
        }
        return text.isBlank() ? null : text.strip();
    }

    private static String date(LocalDate value) {
        return value == null ? tr("no_registrada") : StudentFacts.DATE.format(value);
    }

    private static String nationalities(CharacterProfile value) {
        return value.nacionalidadesConfirmadas().isEmpty() ? tr("no_registradas")
                : String.join(", ", value.nacionalidadesConfirmadas().stream().map(NationalityCatalog::label).toList());
    }

    private void configureDate() {
        birth.setId("confirmedBirthDate");
        birth.setEditable(true);
        birth.setPromptText("dd/MM/yyyy");
        birth.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                boolean future = !empty && isFutureBirthDate(date);
                setDisable(future);
                setStyle(future ? "-fx-text-fill: gray;" : "");
            }
        });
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
                    LocalDate date = parseDate(text);
                    return isFutureBirthDate(date) ? birth.getValue() : date;
                } catch (DateTimeParseException failure) {
                    return birth.getValue();
                }
            }
        });
        birth.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.ENTER && !birth.isShowing() && hasFutureBirthDate()) {
                event.consume();
                showFutureBirthDate();
            }
        });
        birth.focusedProperty().addListener((property, before, focused) -> {
            if (!focused && !birth.isShowing() && hasFutureBirthDate()) {
                Platform.runLater(() -> {
                    if (!birth.isShowing() && hasFutureBirthDate()) showFutureBirthDate();
                });
            }
        });
    }

    private boolean hasFutureBirthDate() {
        try {
            return isFutureBirthDate(parseDate(birth.getEditor().getText()));
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    private static boolean isFutureBirthDate(LocalDate date) {
        return date != null && date.isAfter(LocalDate.now());
    }

    private Node invalidRequiredField() {
        try { MemberEligibility.checkedName(name.getText()); }
        catch (IllegalArgumentException invalid) { return name; }
        if (house.getValue() == null) return house;
        if (role.getValue() == null) return role;
        return null;
    }

    private void showFutureBirthDate() {
        if (getScene() != null && ConfirmationDialog.isOpen(getScene())) return;
        AccessibilitySupport.error(birth, FUTURE_BIRTH_DATE);
        AccessibilitySupport.error(birth.getEditor(), FUTURE_BIRTH_DATE);
        birth.requestFocus();
        ConfirmationDialog.notice(this, tr("fecha_de_nacimiento"), FUTURE_BIRTH_DATE);
    }

    private CharacterProfile value() {
        if (!MemberEligibility.isEligible(name.getText(), house.getValue(), role.getValue())) {
            throw new IllegalArgumentException(tr("indica_el_nombre_la_casa_y_el"));
        }
        var date = parseDate(invalidDate == null ? birth.getEditor().getText() : invalidDate);
        String cleanName = MemberEligibility.checkedName(name.getText());
        var selected = nationalities.values();
        String speciesValue = species.valueAgainst(original == null ? null : original.especie());
        CharacterProfile draft = original == null
                ? new CharacterProfile(UUID.randomUUID(), cleanName, house.getValue(), role.getValue().toString(),
                        null, null, null, speciesValue, null, null, null, null, null, List.of(), date, selected)
                : original.withMemberDetails(cleanName, house.getValue(), role.getValue().toString(), date, selected, speciesValue);
        return draft.withPersonalDetails(editedGender(), draft.alias()).withDescription(editedDescription());
    }

    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) return null;
        LocalDate date = LocalDate.parse(text.strip(), StudentFacts.DATE);
        if (date.getYear() < 1 || date.getYear() > 9999) {
            throw new DateTimeParseException(tr("ano_fuera_de_rango"), text, 0);
        }
        return date;
    }

    void showSaveFailure(Throwable failure) {
        Throwable cause = ApiFailure.cause(failure);
        uncertainCreate = original == null && cause instanceof ApiClient.OperationTimeout;
        if (cause instanceof es.legadoescamado.anuario.characters.MagicRepository.MagicException conflict) {
            error.setText(conflict.reason() == es.legadoescamado.anuario.characters.MagicRepository.Failure.CONFLICT
                    ? tr("la_ficha_cambio_desde_que_la_abriste")
                    : tr("el_miembro_ya_no_esta_disponible"));
        } else if (cause instanceof ApiFailure.ResponseException response) {
            conflict = original != null && response.failure().status() == 409;
            review.setVisible(conflict);
            String message = conflict
                    ? tr("vuelve_a_consultar_la_ficha_vigente_antes") : "";
            error.setText(response.failure().diagnostic() + " " + message + tr("el_borrador_sigue_en_el_formulario"));
        } else if (cause instanceof IllegalStateException || cause instanceof IllegalArgumentException) {
            error.setText(cause.getMessage() + (uncertainCreate
                    ? tr("usa_cancelar_para_volver_al_listado_y")
                    : tr("el_borrador_sigue_en_el_formulario_2")));
        } else error.setText(tr("no_se_pudo_guardar_el_miembro_los"));
        setSaving(false);
    }

    private void reviewVersion(Function<UUID, CompletionStage<Optional<CharacterProfile>>> fetch) {
        setSaving(true);
        useVersion.setVisible(false);
        currentValues.setVisible(true);
        currentValues.setText(tr("consultando_ficha_vigente"));
        fetch.apply(original.id()).whenComplete((result, failure) -> javafx.application.Platform.runLater(() -> {
            setSaving(false);
            if (failure != null || result.isEmpty()) {
                var cause = failure == null ? null : ApiFailure.cause(failure);
                currentValues.setText(cause instanceof ApiFailure.ResponseException response
                        ? response.failure().diagnostic() : failure == null ? tr("el_miembro_ya_no_esta_disponible")
                        : tr("no_se_pudo_consultar_la_ficha_vigente"));
                return;
            }
            var current = result.orElseThrow();
            currentValues.setText(tr("ficha_vigente") + current.nombre() + " · " + current.house().label() + " · "
                    + current.rol() + tr("especie_3") + SpeciesPicker.display(current.especie())
                    + tr("fecha_de_nacimiento_2") + date(current.nacimientoConfirmado())
                    + tr("nacionalidades_2") + nationalities(current)
                    + tr("genero_3") + GenderCatalog.label(current.genero())
                    + tr("descripcion_breve_3") + StudentDetailController.display(current.descripcion()));
            useVersion.setVisible(true);
            useVersion.setOnAction(event -> rebase(current));
        }));
    }

    // Incorpora la versión del servidor en los campos que el usuario dejó intactos.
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
        if (Objects.equals(editedGender(), original.genero())) setGender(current.genero());
        if (Objects.equals(editedDescription(), original.descripcion())) description.setText(current.descripcion());
        original = current;
        showPortrait();
        conflict = false;
        review.setVisible(false);
        useVersion.setVisible(false);
        currentValues.setVisible(false);
        error.setText(tr("revisa_el_borrador_y_confirma_los_cambios"));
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
                || !birth.getEditor().getText().isBlank() || !nationalities.values().isEmpty() || !species.matchesOriginal(null)
                || editedGender() != null || !description.getText().isBlank();
        try {
            return !changes(original, value()).isEmpty();
        } catch (IllegalArgumentException | DateTimeParseException invalid) {
            return true;
        }
    }

    void leave(Runnable after) {
        if (saving) return;
        if (!dirty()) after.run();
        else ConfirmationDialog.ask(this, new ConfirmationDialog.Spec(tr("descartar_cambios"),
                tr("el_borrador_aun_no_se_ha_guardado"), "about", original, List.of(),
                ConfirmationDialog.Kind.WARNING, tr("descartar_cambios")), after);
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
            var suggestion = new Label(tr("sugerencia_de_potterdb") + source, new Label("ⓘ"));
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
        label.getStyleClass().add("member-field-label");
        var block = new VBox(label, content);
        block.setMinWidth(0);
        block.getStyleClass().add("member-field");
        return block;
    }

    private static void arrangeFields(GridPane grid, List<VBox> fields, boolean wide) {
        int columns = wide ? 2 : 1;
        if (grid.getColumnConstraints().size() == columns) return;
        grid.getColumnConstraints().clear();
        for (int i = 0; i < columns; i++) {
            var column = new ColumnConstraints();
            column.setPercentWidth(100.0 / columns);
            column.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().add(column);
        }
        for (int i = 0; i < fields.size(); i++) {
            boolean full = i == 0 || i == fields.size() - 1;
            GridPane.setConstraints(fields.get(i), wide && !full ? (i - 1) % 2 : 0,
                    !wide ? i : full ? (i == 0 ? 0 : 4) : (i - 1) / 2 + 1,
                    full ? columns : 1, 1);
        }
    }

    private static Button button(String text, String id, boolean primary) {
        var button = new Button(text);
        button.setId(id);
        button.getStyleClass().addAll("students-action", "students-footer-action");
        if (primary) button.getStyleClass().add("students-primary");
        return button;
    }
}
