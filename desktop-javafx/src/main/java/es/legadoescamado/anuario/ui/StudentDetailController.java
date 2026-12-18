package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.StudentFacts;
import es.legadoescamado.anuario.characters.MagicRepository;
import es.legadoescamado.anuario.characters.LocationRepository;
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

/** Presenta la ficha y coordina las pestañas de magia, ubicación y multimedia al cambiar de personaje. */
public final class StudentDetailController {
    @FXML private Button back, edit, deleteMember, documentAction, report;
    @FXML private Label demo, feedback, detailName, house, role, description;
    @FXML private HBox summary;
    @FXML private StackPane portraitSlot;
    @FXML private TabPane detailTabs;
    @FXML private ScrollPane personalScroll;
    @FXML private Tab personalTab, magicTab, locationTab, mediaTab;
    @FXML private StudentMagicController magicViewController;
    @FXML private StudentLocationController locationViewController;
    @FXML private ContentStatusController loadStatusController;
    @FXML private GridPane personal;

    private final StudentPortrait portrait = new StudentPortrait("detail-portrait");
    private List<VBox> personalCards = List.of();
    private Runnable returnToList;
    private Consumer<CharacterProfile> editAction;
    private Consumer<CharacterProfile> deleteAction;
    private CharacterProfile profile;
    private boolean demoMode;
    private boolean mediaVisible;
    @FXML private StudentMediaController mediaViewController;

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
        detailTabs.getSelectionModel().selectedItemProperty().addListener((property, before, after) -> {
            magicViewController.setActive(after == magicTab);
            locationViewController.setActive(mediaVisible && after == locationTab);
            mediaViewController.setActive(mediaVisible && after == mediaTab);
        });
        portraitSlot.getChildren().add(portrait);
        personal.widthProperty().addListener((property, before, after) -> {
            double breakpoint = ResponsiveLayout.PERSONAL_COLUMNS_WIDTH;
            if ((before.doubleValue() < breakpoint) != (after.doubleValue() < breakpoint)) {
                arrangePersonalFields();
            }
        });
    }

    void configure(boolean demoMode, MagicRepository magicRepository, LocationRepository locationRepository, Runnable returnToList,
                   Consumer<CharacterProfile> editAction, Consumer<CharacterProfile> deleteAction,
                   es.legadoescamado.anuario.characters.MediaRepository media, Consumer<CharacterProfile> profileUpdated) {
        this.demoMode = demoMode;
        this.returnToList = returnToList;
        this.editAction = editAction;
        this.deleteAction = deleteAction;
        setShown(demo, demoMode);
        magicViewController.configure(magicRepository, documentAction);
        locationViewController.configure(locationRepository, demoMode, saved -> {
            if (!demoMode && profile != null && profile.id().equals(saved.id())) {
                renderPersonal(saved);
                magicViewController.showStudent(saved);
                mediaViewController.showMember(saved);
                profileUpdated.accept(saved);
            }
        });
        mediaViewController.configure(media, saved -> { refreshPortrait(saved); profileUpdated.accept(saved); });
    }

    void onReport(Consumer<CharacterProfile> openReport) {
        if (openReport == null) return;
        report.setGraphic(Icons.create("reports", "detail-action-icon"));
        report.visibleProperty().bind(detailTabs.visibleProperty()
                .and(detailTabs.getSelectionModel().selectedItemProperty().isEqualTo(personalTab)));
        report.managedProperty().bind(report.visibleProperty());
        report.setOnAction(event -> { if (profile != null) openReport.accept(profile); });
    }

    CharacterProfile reportSelection() { return profile; }

    void showLoading() {
        clearProfile();
        loadStatusController.showLoading(tr("cargando_ficha"));
        back.requestFocus();
    }

    void showLoadError(Throwable failure, Runnable retry) {
        String title = tr("no_se_ha_podido_cargar_la_ficha");
        String unexpected = tr("no_se_ha_podido_cargar_la_informacion");
        switch (ApiFailure.cause(failure)) {
            case null -> loadStatusController.showError(title, tr("el_miembro_solicitado_ya_no_esta_disponible"),
                    "", "", retry);
            case ApiClient.OperationTimeout ignored -> loadStatusController.showError(title,
                    tr("el_servidor_esta_tardando_demasiado_en_responder"),
                    tr("tiempo_de_espera_de_fastapi_agotado"), "", retry);
            case ApiClient.ConnectionFailure ignored -> loadStatusController.showError(title,
                    tr("no_se_ha_podido_conectar_con_el"), "", "", retry);
            case ApiFailure.ResponseException response -> {
                var error = response.failure();
                String message = switch (error.status()) {
                    case 404 -> tr("el_miembro_solicitado_ya_no_esta_disponible");
                    case 503 -> tr("uno_de_los_servicios_necesarios_no_esta");
                    case 422 -> "DOCUMENTO_XML_INVALIDO".equals(error.code())
                            ? error.userMessage() : unexpected;
                    case 500 -> "ERROR_PERSISTENCIA".equals(error.code())
                            ? error.userMessage() : unexpected;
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
        magicViewController.showStudent(null);
        locationViewController.showMember(null);
        mediaViewController.showMember(null);
        setShown(documentAction, false);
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
        magicViewController.showStudent(student);
        mediaViewController.showMember(student);
        locationViewController.showMember(student);
        detailTabs.getSelectionModel().selectFirst();
        detailTabs.requestFocus();
        personalScroll.setVvalue(0);
    }

    private void renderPersonal(CharacterProfile student) {
        detailName.setText(student.nombre());
        house.setText(student.house().label());
        house.getStyleClass().setAll("label", "house-label", StudentPortrait.houseStyle(student.house()));
        role.setText(display(student.rol()));
        setShown(description, false);
        refreshPortrait(student);

        var cards = new ArrayList<>(List.of(panel(tr("nombre_completo"), student.nombre()),
                panel(tr("casa"), student.house().label())));
        addFact(cards, StudentFacts.birth(student), tr("fecha_de_nacimiento"));
        addFact(cards, StudentFacts.nationalities(student), tr("nacionalidad"));
        cards.addAll(List.of(panel(tr("especie"), SpeciesPicker.display(student.especie())), panel(tr("genero"), GenderCatalog.label(student.genero())),
                panel(tr("descripcion_breve"), student.descripcion())));
        personalCards = cards;
        personal.getChildren().setAll(personalCards);
        arrangePersonalFields();
    }

    private static void addFact(List<VBox> cards, StudentFacts.Fact fact, String title) {
        switch (fact.status()) {
            case MISSING -> cards.add(panel(title, null));
            case PROVISIONAL -> cards.add(panel(title + tr("sin_confirmar"), fact.values().getFirst()));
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
                    var card = new VBox(heading(tr("nacionalidades")), values);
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

    void setMediaVisible(boolean visible) {
        mediaVisible = visible;
        locationViewController.setActive(visible && detailTabs.getSelectionModel().getSelectedItem() == locationTab);
        mediaViewController.setActive(visible && detailTabs.getSelectionModel().getSelectedItem() == mediaTab);
    }

    void selectMediaTab() { detailTabs.getSelectionModel().select(mediaTab); }

    boolean closeMediaViewer() { return mediaViewController.closeViewer(); }

    boolean downloadFromViewer() { return mediaViewController.downloadFromViewer(); }

    boolean deleteViewerItem() { return mediaViewController.deleteViewerItem(); }

    boolean refreshDisplayedData(Runnable refreshProfile) {
        if (profile == null || blocksClose() || magicViewController.editing() || locationViewController.editing()) return false;
        var tab = detailTabs.getSelectionModel().getSelectedItem();
        if (tab == mediaTab) return mediaViewController.refreshGallery();
        if (tab == magicTab) magicViewController.load();
        else if (tab == locationTab) locationViewController.load();
        else refreshProfile.run();
        return true;
    }

    private void refreshPortrait(CharacterProfile member) {
        profile = member;
        portrait.show(member, StudentPortrait.image(member.fotografia(), 520, demoMode));
    }

    static String display(String value) {
        return value == null || value.isBlank() ? tr("no_registrado") : value;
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
        if (mediaViewController.isBusy()) return;
        leaveMagic(() -> {
            locationViewController.setActive(false);
            returnToList.run();
        });
    }

    @FXML
    private void editStudent() {
        if (profile == null || detailTabs.getSelectionModel().getSelectedItem() != personalTab
                || mediaViewController.isBusy()) return;
        leaveMagic(() -> editAction.accept(profile));
    }

    @FXML
    private void deleteMember() {
        if (profile != null && detailTabs.getSelectionModel().getSelectedItem() == personalTab
                && !magicViewController.isSaving() && !locationViewController.busy()) deleteAction.accept(profile);
    }

    void showDeleteFailure(String message) {
        showNotice(message);
    }

    void showNotice(String message) {
        feedback.setText(message);
        setShown(feedback, true);
    }

    boolean blocksClose() {
        return mediaViewController.isBusy() || magicViewController.blocksClose() || locationViewController.blocksClose();
    }

    void leaveMagic(Runnable action) {
        if (mediaViewController.isBusy()) return;
        if (magicViewController.editing()) detailTabs.getSelectionModel().select(magicTab);
        magicViewController.leave(() -> {
            if (locationViewController.editing()) detailTabs.getSelectionModel().select(locationTab);
            locationViewController.leave(action);
        });
    }
}
