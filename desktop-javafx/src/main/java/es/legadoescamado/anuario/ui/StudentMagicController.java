package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.CharacterProfile.Magia;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.MagicRepository;
import es.legadoescamado.anuario.characters.MagicRepository.MagicException;
import es.legadoescamado.anuario.api.ApiFailure;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/** Coordina la edición del patronus, las varitas y el historial con la versión del documento de magia. */
public final class StudentMagicController {
    @FXML private ScrollPane scroll;
    @FXML private VBox content, patronus, wands, history, formFooter;
    @FXML private Label status, formMessage;
    @FXML private FlowPane formActions;

    private MagicRepository repository;
    private UUID studentId;
    private CharacterProfile member;
    private Magia document;
    private Button documentAction;
    private VBox editor;
    private TextInputControl input;
    private String originalText;
    private boolean ready, busy, conflict;
    private boolean remote, editable, active, checked;
    private java.util.function.BooleanSupplier creationDirty;
    private long request;
    private double readPosition;

    void configure(MagicRepository repository, Button documentAction) {
        this.repository = repository;
        remote = repository != null && repository.requiresCompleteDocument();
        this.documentAction = documentAction;
        documentAction.setOnAction(event -> manageDocument());
    }

    void showStudent(CharacterProfile member) {
        request++;
        this.member = member;
        studentId = member == null ? null : member.id();
        ready = member != null && (repository == null || remote);
        checked = false;
        editable = repository != null && !remote;
        busy = false;
        document = ready ? member.magia() : null;
        editor = null;
        creationDirty = null;
        input = null;
        conflict = false;
        readPosition = 0;
        render();
        scroll.setVvalue(0);
    }

    void setActive(boolean value) {
        active = value;
        updateDocumentAction();
        if (active) load();
    }

    private void updateDocumentAction() {
        shown(documentAction, active && editable && member != null);
    }

    void load() {
        if (studentId == null || repository == null || busy || (ready && (!remote || checked))) return;
        if (remote && !checked) {
            long sequence = request;
            busy = true;
            repository.supportsMagic().whenComplete((supported, failure) -> Platform.runLater(() -> {
                // Solo la consulta más reciente puede actualizar el documento mostrado.
                if (sequence != request) return;
                busy = false;
                if (failure != null) {
                    checked = false;
                    editable = false;
                    render();
                    content.getChildren().addAll(text(errorText(failure, false)),
                            button(tr("reintentar"), "retryMagicContract", "sync", "", this::load));
                    return;
                }
                checked = true;
                editable = Boolean.TRUE.equals(supported);
                if (editable) fetchDocument();
                else render();
            }));
            return;
        }
        fetchDocument();
    }

    private void fetchDocument() {
        busy = true;
        render();
        long sequence = ++request;
        repository.findMagic(studentId).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (sequence != request) return;
            busy = false;
            if (failure == null) {
                document = result.orElse(null);
                ready = true;
                render();
            } else {
                ready = false;
                document = null;
                render();
                status.setText(errorText(failure, false));
                content.getChildren().setAll(status, actions(button(tr("reintentar"), "retryMagic", "sync", "", this::load)));
            }
        }));
    }

    private void render() {
        shown(formFooter, false);
        updateDocumentAction();
        documentAction.setDisable(!editable || !ready || busy);
        documentAction.getStyleClass().removeAll("students-primary", "magic-danger");
        documentAction.getStyleClass().add(document == null ? "students-primary" : "magic-danger");
        documentAction.setText(document == null
                ? (remote ? tr("anadir_informacion_magica") : tr("crear_ficha_xml")) : tr("dar_de_baja_ficha_xml"));
        documentAction.setGraphic(Icons.create(document == null ? "add" : "delete", "detail-action-icon"));
        status.setText(busy ? tr("cargando_ficha_xml") : ready ? readStatus() : "");
        content.getChildren().setAll(status);
        if (ready && !editable) content.getChildren().add(text(remote && !checked
                ? tr("pendiente_de_comprobar_la_disponibilidad_de_edicion")
                : tr("la_edicion_de_magia_aun_no_esta")));
        if (remote && editable && ready && !busy) {
            content.getChildren().add(actions(button(tr("actualizar"), "refreshMagic", "sync", "", this::fetchDocument)));
        }
        if (document == null) return;
        renderPatronus();
        renderWands();
        renderHistory();
        content.getChildren().addAll(patronus, wands, history);
    }

    private String readStatus() {
        if (editable) {
            if (document == null) return tr("miembro_sin_ficha_xml");
            return tr("ficha_xml_registrada") + (document.revision() == null ? "" : tr("revision") + document.revision());
        }
        return switch (member.magicRead()) {
            case OMITTED -> tr("fastapi_no_incluyo_el_complemento_magico_en");
            case ABSENT -> tr("miembro_sin_ficha_xml");
            case PARTIAL -> tr("fastapi_devolvio_un_complemento_magico_incompleto");
            case COMPLETE -> (document.empty() ? tr("ficha_xml_sin_datos_registrados") : tr("ficha_xml_registrada"))
                    + (member.magicRevision() == null ? "" : tr("revision") + member.magicRevision());
        };
    }

    private void renderPatronus() {
        patronus.getChildren().setAll(title("Patronus", "patronus"));
        if (document.patronus() == null) {
            patronus.getChildren().addAll(text(missingField(tr("patronus_no_registrado"))), actions(button(tr("anadir_patronus"),
                    "addPatronus", "add", "students-primary", () -> editPatronus(null))));
        } else {
            patronus.getChildren().addAll(text(document.patronus()), actions(
                    button(tr("editar_patronus"), "editPatronus", "edit", "", () -> editPatronus(document.patronus())),
                    button(tr("eliminar_patronus"), "deletePatronus", "delete", "magic-danger",
                            () -> delete(tr("eliminar_patronus"), tr("se_eliminara_el_patronus") + document.patronus() + "».",
                                    () -> update(new Magia(null, document.varitas(), document.historia()))))));
            hideRequiredRemoval(patronus);
        }
    }

    private void editPatronus(String value) {
        edit(value == null ? tr("anadir_patronus") : tr("editar_patronus"), "Patronus",
                value, false, document::withPatronus);
    }

    private void renderWands() {
        wands.getChildren().setAll(title(tr("varitas"), "wand"));
        if (document.varitas().isEmpty()) wands.getChildren().add(text(missingField(tr("varitas_no_registradas"))));
        for (int index = 0; index < document.varitas().size(); index++) {
            int position = index;
            String description = document.varitas().get(index);
            var edit = button(tr("editar"), "editWand-" + index, "edit", "",
                    () -> editWand(position, description));
            edit.setAccessibleText(tr("editar_varita") + description);
            edit.getStyleClass().add("magic-wand-edit");
            var remove = button(tr("eliminar"), "deleteWand-" + index, "delete", "magic-danger",
                    () -> delete(tr("eliminar_varita"), tr("eliminar_esta_varita") + description,
                            () -> update(document.withoutWand(position))));
            remove.setAccessibleText(tr("eliminar_varita_2") + description);
            remove.getStyleClass().add("magic-wand-delete");
            var row = new VBox(title(description, "wand"), actions(edit, remove));
            row.getStyleClass().add("magic-wand");
            row.setMinWidth(0);
            wands.getChildren().add(row);
        }
        wands.getChildren().add(actions(button(tr("anadir_varita"), "addWand", "add", "students-primary",
                () -> editWand(document.varitas().size(), null))));
    }

    private void editWand(int index, String value) {
        edit(value == null ? tr("anadir_varita") : tr("editar_varita_2"), tr("descripcion_de_la_varita"),
                value, true, description -> document.withWand(index, description));
    }

    private void renderHistory() {
        history.getChildren().setAll(title(tr("historia_ampliada"), "book"));
        if (document.historia() == null) {
            history.getChildren().addAll(text(missingField(tr("historia_ampliada_no_registrada"))), actions(button(tr("crear_historia"),
                    "addHistory", "add", "students-primary", () -> editHistory(null))));
        } else {
            var value = text(document.historia());
            value.getStyleClass().add("magic-history");
            history.getChildren().addAll(value, actions(
                    button(tr("editar_historia"), "editHistory", "edit", "", () -> editHistory(document.historia())),
                    button(tr("eliminar_historia"), "deleteHistory", "delete", "magic-danger",
                            () -> delete(tr("eliminar_historia"), tr("eliminar_la_historia_ampliada_de_este_miembro"),
                                    () -> update(new Magia(document.patronus(), document.varitas(), null))))));
            hideRequiredRemoval(history);
        }
    }

    private void hideRequiredRemoval(VBox panel) {
        if (remote) {
            var row = (FlowPane) panel.getChildren().getLast();
            row.getChildren().removeLast();
        }
    }

    private void editHistory(String value) {
        edit(value == null ? tr("crear_historia") : tr("editar_historia"), tr("historia_ampliada"),
                value, true, document::withHistory);
    }

    private void manageDocument() {
        if (!editable || !ready || busy || editor != null) return;
        if (document == null) {
            if (remote) {
                newRemoteDocument();
                return;
            }
            confirmOperation(tr("crear_ficha_xml"), tr("se_creara_una_ficha_magica_vacia"), "add",
                    ConfirmationDialog.Kind.NORMAL, tr("confirmar_creacion"),
                    () -> submit(repository.createMagic(studentId), Function.identity()));
        } else {
            delete(tr("dar_de_baja_ficha_xml"),
                    tr("se_eliminaran_el_patronus_las_varitas_y")
                            + tr("el_miembro_y_sus_datos_personales_fotografias"),
                    () -> submit(repository.deleteMagic(studentId, document), ignored -> null));
        }
    }

    private void newRemoteDocument() {
        var patronusInput = new TextField();
        patronusInput.setId("newMagicPatronus");
        var wandsInput = new TextArea();
        wandsInput.setId("newMagicWands");
        wandsInput.setPrefRowCount(3);
        var historyInput = new TextArea();
        historyInput.setId("newMagicHistory");
        historyInput.setPrefRowCount(6);
        historyInput.setWrapText(true);
        for (var area : java.util.List.of(wandsInput, historyInput)) area.getStyleClass().add("anuario-scroll");
        var patronusLabel = text("Patronus");
        patronusLabel.setLabelFor(patronusInput);
        var wandsLabel = text(tr("varitas_una_por_linea_opcional"));
        wandsLabel.setLabelFor(wandsInput);
        var historyLabel = text(tr("historia_ampliada"));
        historyLabel.setLabelFor(historyInput);
        AccessibilitySupport.describe(patronusInput, tr("patronus_entre_1_y_100_caracteres_para"));
        AccessibilitySupport.describe(wandsInput, tr("opcional_una_varita_por_linea_hasta_300"));
        AccessibilitySupport.describe(historyInput, tr("historia_ampliada_entre_1_y_10000_caracteres"));
        for (var field : java.util.List.of(patronusInput, wandsInput, historyInput)) {
            field.textProperty().addListener((p, o, n) -> AccessibilitySupport.error(field, null));
        }
        openEditor(tr("anadir_informacion_magica"), patronusLabel, patronusInput, wandsLabel, wandsInput,
                historyLabel, historyInput);
        creationDirty = () -> !patronusInput.getText().isEmpty() || !wandsInput.getText().isEmpty()
                || !historyInput.getText().isEmpty();
        commands(tr("guardar"), "saveMagic", "save", "students-primary", () -> {
            if (busy) return;
            try {
                var draft = new Magia(patronusInput.getText(), wandsInput.getText().lines()
                        .map(String::strip).filter(line -> !line.isEmpty()).toList(), historyInput.getText());
                submit(repository.createMagic(studentId, draft), Function.identity());
            } catch (IllegalArgumentException failure) {
                message(failure.getMessage(), true);
                formMessage.requestFocus();
            }
        });
        patronusInput.requestFocus();
    }

    private void edit(String title, String field, String value, boolean multiline, Function<String, Magia> change) {
        originalText = value == null ? "" : value;
        if (multiline) {
            var area = new TextArea(originalText);
            area.setWrapText(true);
            area.setPrefRowCount(3);
            if (field.equals(tr("historia_ampliada"))) {
                area.prefHeightProperty().bind(scroll.viewportBoundsProperty().map(bounds -> bounds.getHeight() / 2));
            }
            area.getStyleClass().addAll("anuario-scroll", "magic-textarea");
            input = area;
        } else {
            input = new TextField(originalText);
        }
        input.setId("magicInput");
        var label = text(field);
        String instructions = field.equals(tr("historia_ampliada")) ? tr("historia_ampliada_hasta_10000_caracteres_en_la")
                : field.equals("Patronus") ? tr("patronus_hasta_100_caracteres_en_la_api")
                : tr("describe_la_varita_hasta_300_caracteres_en");
        AccessibilitySupport.field(label, input, instructions);
        input.textProperty().addListener((p, o, n) -> AccessibilitySupport.error(input, null));
        openEditor(title, label, input);
        commands(tr("guardar"), "saveMagic", "save", "students-primary", () -> {
            try {
                Magia edited = change.apply(input.getText());
                if (java.util.Objects.equals(document.patronus(), edited.patronus())
                        && document.varitas().equals(edited.varitas())
                        && java.util.Objects.equals(document.historia(), edited.historia())) {
                    message(tr("no_hay_cambios_que_guardar"), false);
                    return;
                }
                String before = summarize(originalText);
                String after = summarize(input.getText());
                ConfirmationDialog.ask(editor, new ConfirmationDialog.Spec(title,
                        tr("revisa_antes_de_guardar_el_complemento"), "save", member,
                        java.util.List.of(field + ": " + before + " → " + after),
                        ConfirmationDialog.Kind.NORMAL, tr("confirmar_cambios")), () -> update(edited));
            } catch (IllegalArgumentException failure) {
                message(failure.getMessage(), true);
                input.requestFocus();
            }
        });
        input.requestFocus();
    }

    private void delete(String title, String description, Runnable confirmed) {
        confirmOperation(title, description, "delete", ConfirmationDialog.Kind.DESTRUCTIVE,
                tr("confirmar_eliminacion"), confirmed);
    }

    private void confirmOperation(String title, String description, String icon, ConfirmationDialog.Kind kind,
                                  String confirmText, Runnable operation) {
        ConfirmationDialog.ask(content, new ConfirmationDialog.Spec(title, description, icon, member,
                java.util.List.of(), kind, confirmText), () -> {
            if (editor == null) {
                openEditor(title, text(description));
                commands(tr("reintentar"), "retryMagicWrite", "sync", "",
                        () -> confirmOperation(title, description, icon, kind, confirmText, operation));
            }
            operation.run();
        });
    }

    private static String summarize(String value) {
        String text = value.strip().replaceAll("\\s+", " ");
        if (text.isEmpty()) return tr("no_registrado");
        int length = text.codePointCount(0, text.length());
        return length <= 110 ? text : text.substring(0, text.offsetByCodePoints(0, 110))
                + "… (" + length + tr("caracteres");
    }

    private void openEditor(String title, Node... fields) {
        readPosition = scroll.getVvalue();
        editor = new VBox(title(title, "edit"));
        editor.getStyleClass().addAll("detail-panel", "magic-panel");
        editor.setMinWidth(0);
        editor.getChildren().addAll(fields);
        content.getChildren().setAll(editor);
        scroll.setVvalue(0);
        documentAction.setDisable(true);
        shown(formFooter, true);
        message("", false);
    }

    private void commands(String label, String id, String icon, String style, Runnable action) {
        var cancel = button(tr("cancelar"), "cancelMagic", "cancel", "", () -> leave(() -> {}));
        formActions.getChildren().setAll(cancel, button(label, id, icon, style, action));
        cancel.requestFocus();
    }

    void leave(Runnable after) {
        if (busy && editor != null) return;
        if (editor == null) {
            after.run();
        } else if (dirty()) {
            ConfirmationDialog.ask(editor, new ConfirmationDialog.Spec(tr("descartar_cambios"),
                    tr("hay_cambios_sin_guardar_al_descartarlos_se"),
                    "about", member, java.util.List.of(), ConfirmationDialog.Kind.WARNING, tr("descartar_cambios")), () -> {
                        closeEditor();
                        after.run();
                    });
        } else {
            closeEditor();
            after.run();
        }
    }

    private void message(String value, boolean error) {
        formMessage.setText(value);
        formMessage.getStyleClass().remove("magic-error");
        if (error) formMessage.getStyleClass().add("magic-error");
        if (input != null) AccessibilitySupport.error(input, error ? value : null);
        shown(formMessage, !value.isEmpty());
    }

    private void update(Magia edited) {
        submit(repository.updateMagic(studentId, document, edited), Function.identity());
    }

    private <T> void submit(CompletionStage<T> operation, Function<T, Magia> result) {
        long sequence = ++request;
        busy = true;
        editor.setDisable(true);
        formActions.setDisable(true);
        message(tr("guardando"), false);
        operation.whenComplete((saved, failure) -> Platform.runLater(() -> {
            if (sequence != request) return;
            busy = false;
            editor.setDisable(false);
            formActions.setDisable(false);
            if (failure == null) {
                document = result.apply(saved);
                closeEditor();
            } else {
                message(errorText(failure, true), true);
                var cause = failure instanceof CompletionException ? failure.getCause() : failure;
                if (cause instanceof MagicException error
                        && error.reason() == MagicRepository.Failure.CONFLICT) offerReview();
                if (input != null) input.requestFocus();
                else if (editor != null) {
                    String diagnostic = errorText(failure, true);
                    String target = diagnostic.startsWith("Patronus") ? "#newMagicPatronus"
                            : diagnostic.startsWith("Historia") ? "#newMagicHistory"
                            : diagnostic.startsWith("Varita") ? "#newMagicWands" : null;
                    Node invalid = target == null ? null : editor.lookup(target);
                    if (invalid != null) {
                        AccessibilitySupport.error(invalid, diagnostic);
                        invalid.requestFocus();
                    } else formMessage.requestFocus();
                }
            }
        }));
    }

    private void offerReview() {
        conflict = true;
        formActions.getChildren().get(1).setDisable(true);
        var current = text("");
        shown(current, false);
        var review = button(tr("consultar_ficha_vigente"), "reviewMagic", "view", "", () -> {});
        review.setOnAction(event -> {
            long sequence = request;
            review.setDisable(true);
            repository.findMagic(studentId).whenComplete((result, failure) -> Platform.runLater(() -> {
                if (sequence != request || !conflict) return;
                shown(current, true);
                current.setText(failure == null ? result.map(value ->
                        tr("ficha_vigente_patronus") + StudentDetailController.display(value.patronus())
                                + tr("varitas_2") + StudentDetailController.display(String.join("\n", value.varitas()))
                                + tr("historia_2") + StudentDetailController.display(value.historia()))
                        .orElse(tr("actualmente_no_existe_una_ficha_xml")) : errorText(failure, false));
                review.setDisable(false);
            }));
        });
        editor.getChildren().addAll(review, current);
    }

    private void closeEditor() {
        editor = null;
        input = null;
        creationDirty = null;
        formActions.getChildren().clear();
        if (conflict) {
            conflict = false;
            ready = false;
            document = null;
            load();
            return;
        }
        render();
        scroll.setVvalue(readPosition);
        scroll.requestFocus();
    }

    private static String errorText(Throwable failure, boolean saving) {
        var cause = failure instanceof CompletionException ? failure.getCause() : failure;
        if (cause instanceof MagicException error) {
            return switch (error.reason()) {
                case STUDENT_MISSING -> tr("el_miembro_ya_no_esta_disponible");
                case CONFLICT -> tr("la_ficha_xml_cambio_puedes_consultar_la");
                case UNAVAILABLE -> tr("el_servicio_de_complementos_no_esta_disponible");
            };
        }
        if (cause instanceof IllegalArgumentException) return cause.getMessage();
        var service = ApiFailure.serviceIssue(cause);
        if (service.isPresent()) {
            var issue = service.orElseThrow();
            return issue.detail() + (issue.requestId().isEmpty() ? "" : tr("referencia") + issue.requestId());
        }
        if (cause instanceof ApiFailure.ResponseException response) return response.failure().diagnostic();
        if (cause instanceof es.legadoescamado.anuario.api.ApiClient.ProtocolFailure protocol) return protocol.getMessage();
        if (cause instanceof es.legadoescamado.anuario.api.ApiClient.OperationTimeout timeout) return timeout.getMessage();
        if (cause instanceof es.legadoescamado.anuario.api.ApiClient.ConnectionFailure connection) return connection.getMessage();
        return saving ? tr("no_se_pudo_confirmar_el_guardado_conserva")
                : tr("no_se_pudo_consultar_la_ficha_xml");
    }

    boolean editing() { return editor != null; }

    private String missingField(String absent) {
        return repository == null && member.magicRead() == CharacterProfile.MagicRead.PARTIAL
                ? tr("sin_confirmar_respuesta_parcial") : absent;
    }

    boolean isSaving() { return busy && editor != null; }

    boolean blocksClose() {
        return editor != null && (busy || dirty());
    }

    private boolean dirty() {
        return creationDirty != null ? creationDirty.getAsBoolean()
                : input != null && !originalText.equals(input.getText());
    }

    private static Label title(String value, String icon) {
        var label = text(value);
        label.getStyleClass().add("detail-field-title");
        label.setGraphic(Icons.create(icon, "detail-action-icon"));
        return label;
    }

    private static Label text(String value) {
        var label = new Label(value);
        label.setWrapText(true);
        label.setMinWidth(0);
        return label;
    }

    private FlowPane actions(Button... controls) {
        var row = new FlowPane(controls);
        row.getStyleClass().add("magic-actions");
        row.setMinWidth(0);
        shown(row, editable);
        row.setDisable(busy);
        return row;
    }

    private Button button(String text, String id, String icon, String style, Runnable action) {
        var button = new Button(text, Icons.create(icon, "detail-action-icon"));
        button.setId(id);
        button.getStyleClass().addAll("students-action", "magic-action");
        if (!style.isEmpty()) button.getStyleClass().add(style);
        button.setDisable(repository == null);
        button.setOnAction(event -> action.run());
        return button;
    }

    private static void shown(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
