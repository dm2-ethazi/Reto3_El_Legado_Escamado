package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.StudentFacts;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tab;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class StudentDetailController {
    @FXML private Button back, edit, deleteMember;
    @FXML private Label demo, feedback, detailName, house, role, description;
    @FXML private HBox summary;
    @FXML private StackPane portraitSlot;
    @FXML private TabPane detailTabs;
    @FXML private ScrollPane personalScroll;
    @FXML private Tab personalTab;
    @FXML private ContentStatusController loadStatusController;
    @FXML private GridPane personal;
    @FXML private ScrollPane magicView;

    private VBox magic;

    private final StudentPortrait portrait = new StudentPortrait("detail-portrait");
    private List<VBox> personalCards = List.of();
    private Runnable returnToList;
    private Consumer<CharacterProfile> editAction;
    private Consumer<CharacterProfile> deleteAction;
    private CharacterProfile profile;
    private boolean demoMode;

    @FXML
    private void initialize() {
        back.setGraphic(Icons.create("back", "detail-action-icon"));
        edit.setGraphic(Icons.create("edit", "detail-action-icon"));
        deleteMember.setGraphic(Icons.create("delete", "detail-action-icon"));
        var personalActions = detailTabs.visibleProperty()
                .and(detailTabs.getSelectionModel().selectedItemProperty().isEqualTo(personalTab));
        for (var button : List.of(edit, deleteMember)) {
            button.visibleProperty().bind(personalActions);
            button.managedProperty().bind(button.visibleProperty());
        }
        portraitSlot.getChildren().add(portrait);
        magic = (VBox) magicView.getContent();
        personal.widthProperty().addListener((property, before, after) -> {
            double breakpoint = ResponsiveLayout.PERSONAL_COLUMNS_WIDTH;
            if ((before.doubleValue() < breakpoint) != (after.doubleValue() < breakpoint)) {
                arrangePersonalFields();
            }
        });
    }

    void configure(boolean demoMode, Runnable returnToList, Consumer<CharacterProfile> editAction,
                   Consumer<CharacterProfile> deleteAction) {
        this.demoMode = demoMode;
        this.returnToList = returnToList;
        this.editAction = editAction;
        this.deleteAction = deleteAction;
        setShown(demo, demoMode);
    }

    void showLoading() {
        clearProfile();
        loadStatusController.showLoading("Cargando ficha…");
        back.requestFocus();
    }

    void showLoadError(Throwable failure, Runnable retry) {
        String title = "No se ha podido cargar la ficha";
        String unexpected = "No se ha podido cargar la información del miembro.";
        switch (ApiFailure.cause(failure)) {
            case null -> loadStatusController.showError(title, "El miembro solicitado ya no está disponible.",
                    "", "", retry);
            case ApiClient.OperationTimeout ignored -> loadStatusController.showError(title,
                    "El servidor está tardando demasiado en responder. Comprueba la conexión e inténtalo de nuevo",
                    "Tiempo de espera de FastAPI agotado", "", retry);
            case ApiClient.ConnectionFailure ignored -> loadStatusController.showError(title,
                    "No se ha podido conectar con el servidor.", "", "", retry);
            case ApiFailure.ResponseException response -> {
                var error = response.failure();
                String message = switch (error.status()) {
                    case 404 -> "El miembro solicitado ya no está disponible.";
                    case 503 -> "Uno de los servicios necesarios no está disponible.";
                    default -> unexpected;
                };
                String serviceDetail = ApiFailure.serviceIssue(response)
                        .map(ApiFailure.ServiceIssue::detail).orElse("");
                loadStatusController.showError(title, message, serviceDetail, error.requestId(), retry);
            }
            case ApiClient.ProtocolFailure protocol -> loadStatusController.showError(title, unexpected,
                    "", protocol.requestId(), retry);
            default -> loadStatusController.showError(title, unexpected, "", "", retry);
        }
    }

    void clearProfile() {
        loadStatusController.hide();
        profile = null;
        portrait.clear();
        magic.getChildren().clear();
        edit.setDisable(true);
        deleteMember.setDisable(true);
        setShown(feedback, false);
        setShown(summary, false);
        setShown(detailTabs, false);
    }

    void showProfile(CharacterProfile student) {
        loadStatusController.hide();
        profile = student;
        edit.setDisable(false);
        deleteMember.setDisable(false);
        setShown(feedback, false);
        setShown(summary, true);
        setShown(detailTabs, true);
        renderPersonal(student);
        renderMagic(student.magia());
        magicView.setVvalue(0);
        detailTabs.getSelectionModel().selectFirst();
        detailTabs.requestFocus();
        personalScroll.setVvalue(0);
    }

    private void renderMagic(CharacterProfile.Magia complement) {
        magic.getChildren().clear();
        if (complement == null) {
            magic.getChildren().add(wrapping("Miembro sin ficha XML."));
            return;
        }

        var wands = new VBox(heading("Varitas"));
        wands.getStyleClass().addAll("detail-panel", "magic-panel");
        if (complement.varitas().isEmpty()) {
            wands.getChildren().add(wrapping("No registrado"));
        } else {
            for (String description : complement.varitas()) {
                var wand = wrapping(description);
                wand.setMaxWidth(Double.MAX_VALUE);
                wand.getStyleClass().add("magic-wand");
                wands.getChildren().add(wand);
            }
        }
        var history = panel("Historia ampliada", complement.historia());
        history.getChildren().getLast().getStyleClass().add("magic-history");
        magic.getChildren().addAll(wrapping("Ficha XML registrada"),
                panel("Patronus", complement.patronus()), wands, history);
    }

    private void renderPersonal(CharacterProfile student) {
        detailName.setText(student.nombre());
        house.setText(student.house().label());
        house.getStyleClass().setAll("label", "house-label", StudentPortrait.houseStyle(student.house()));
        role.setText(display(student.rol()));
        description.setText(display(student.descripcion()));
        refreshPortrait(student);

        var cards = new ArrayList<>(List.of(panel("Nombre completo", student.nombre()),
                panel("Casa", student.house().label())));
        addFact(cards, StudentFacts.birth(student), "Fecha de nacimiento");
        addFact(cards, StudentFacts.nationalities(student), "Nacionalidad");
        cards.addAll(List.of(panel("Especie", SpeciesCatalog.label(student.especie())), panel("Género", student.genero()),
                panel("Descripción", student.descripcion())));
        personalCards = cards;
        personal.getChildren().setAll(personalCards);
        arrangePersonalFields();
    }

    private static void addFact(List<VBox> cards, StudentFacts.Fact fact, String title) {
        switch (fact.status()) {
            case MISSING -> cards.add(panel(title, null));
            case PROVISIONAL -> cards.add(panel(title + " (sin confirmar)", fact.values().getFirst()));
            case CONFIRMED -> {
                if (fact.values().size() == 1) {
                    cards.add(panel(title, fact.values().getFirst()));
                } else {
                    var values = new FlowPane();
                    values.getStyleClass().add("detail-gallery");
                    for (String value : fact.values()) {
                        var tag = wrapping(value);
                        tag.getStyleClass().add("nationality-tag");
                        values.getChildren().add(tag);
                    }
                    var card = new VBox(heading("Nacionalidades"), values);
                    card.getStyleClass().add("detail-panel");
                    cards.add(card);
                }
            }
        }
    }

    private void arrangePersonalFields() {
        int columns = personal.getWidth() >= ResponsiveLayout.PERSONAL_COLUMNS_WIDTH ? 2 : 1;
        personal.getColumnConstraints().clear();
        for (int index = 0; index < columns; index++) {
            var constraint = new ColumnConstraints();
            constraint.setPercentWidth(100.0 / columns);
            personal.getColumnConstraints().add(constraint);
        }
        for (int index = 0; index < personalCards.size(); index++) {
            boolean descriptionTile = index == personalCards.size() - 1;
            GridPane.setConstraints(personalCards.get(index), index % columns, index / columns,
                    descriptionTile ? columns : 1, 1);
        }
    }

    private void refreshPortrait(CharacterProfile member) {
        profile = member;
        portrait.show(member, StudentPortrait.image(member.fotografia(), 520, demoMode));
    }

    static String display(String value) {
        return value == null || value.isBlank() ? "No registrado" : value;
    }

    private static VBox panel(String title, String value) {
        var panel = new VBox(heading(title), wrapping(display(value)));
        panel.getStyleClass().add("detail-panel");
        return panel;
    }

    private static Label heading(String title) {
        var label = wrapping(title);
        label.getStyleClass().add("detail-field-title");
        return label;
    }

    private static Label wrapping(String value) {
        var label = new Label(value);
        label.setWrapText(true);
        label.setMinWidth(0);
        return label;
    }

    static void setShown(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    @FXML
    private void goBack() {
        returnToList.run();
    }

    @FXML
    private void editStudent() {
        if (profile != null && detailTabs.getSelectionModel().getSelectedItem() == personalTab) {
            editAction.accept(profile);
        }
    }

    @FXML
    private void deleteMember() {
        if (profile != null && detailTabs.getSelectionModel().getSelectedItem() == personalTab) {
            deleteAction.accept(profile);
        }
    }

    void showDeleteFailure(String message) {
        showNotice(message);
    }

    void showNotice(String message) {
        feedback.setText(message);
        setShown(feedback, true);
    }

}
