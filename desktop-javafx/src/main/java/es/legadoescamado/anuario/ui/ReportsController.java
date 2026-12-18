package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.AppLog;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.ListCell;
import javafx.util.StringConverter;
import es.legadoescamado.anuario.reports.JasperReportsService;
import es.legadoescamado.anuario.reports.ReportData;
import es.legadoescamado.anuario.reports.ReportPdf;
import es.legadoescamado.anuario.reports.ReportPhoto;
import es.legadoescamado.anuario.reports.ReportPreparation;
import javafx.beans.binding.Bindings;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.ByteArrayInputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Coordina la selección de personajes, la generación de informes, la vista previa y las exportaciones. */
public final class ReportsController {
    private static final double CONFIGURATION_MIN = 282;
    private static final double CONFIGURATION_MAX = 440;
    private static final double PREVIEW_MIN = 305;
    private static final double PANEL_GAP = 14;

    @FXML private Label filters, selected, demoLabel, status, pageNumber;
    @FXML private Label format, selectedHouse, selectedDetails;
    @FXML private BorderPane workspace;
    @FXML private VBox emptyPreview;
    @FXML private HBox memberCard;
    @FXML private StackPane portraitSlot, emptyIcon, paperArea;
    @FXML private FlowPane activity, previewToolbar;
    @FXML private Button listing, individual, cancel, previous, next, smaller, larger, fit, export, closePreview;
    @FXML private Button returnFromReports;
    @FXML private ScrollPane preview, configuration;
    @FXML private ImageView pageImage;
    @FXML private ProgressIndicator progress;

    private final String ALL = tr("todas");
    private final SpeciesCatalog.Entry ALL_SPECIES = new SpeciesCatalog.Entry("all", tr("todas_las_especies"), null, List.of());
    private static final int PICKER_PAGE_SIZE = 30;
    @FXML private ToggleGroup reportType;
    @FXML private ToggleButton listingType, individualType;
    @FXML private VBox listingOptions, individualOptions, selectionForm;
    @FXML private TextField listingName, personName, customSpecies;
    @FXML private ComboBox<String> houseFilter, roleFilter;
    @FXML private ComboBox<SpeciesCatalog.Entry> speciesFilter;
    @FXML private ComboBox<CharacterProfile> personResults;
    @FXML private Button searchPerson, personPrevious, personNext, resetFilters;
    @FXML private Label personCount;
    @FXML private Label listingNameLabel, houseFilterLabel, roleFilterLabel, speciesFilterLabel,
            personNameLabel, personResultsLabel;
    private int pickerPage, pickerTotal;
    private boolean filling;

    private final JasperReportsService jasper = new JasperReportsService();
    private CharacterRepository repository;
    private CharacterRepository.Query query;
    private CharacterProfile member;
    private boolean demo;
    private Runnable back;
    private Task<?> operation;
    private ReportPdf document;
    private int page;
    private final IntegerProperty zoom = new SimpleIntegerProperty();
    private boolean photoOmitted;
    private final StudentPortrait portrait = new StudentPortrait("reports-portrait");
    private CharacterProfile displayedMember;

    @FXML
    private void initialize() {
        AccessibilitySupport.field(listingNameLabel, listingName, tr("filtro_opcional_por_nombre_afecta_a_todo"));
        AccessibilitySupport.field(houseFilterLabel, houseFilter, tr("selecciona_una_casa_o_todas"));
        AccessibilitySupport.field(roleFilterLabel, roleFilter, tr("selecciona_un_rol_o_todos"));
        AccessibilitySupport.field(speciesFilterLabel, speciesFilter, tr("selecciona_una_especie_o_todas_las_especies"));
        AccessibilitySupport.field(personNameLabel, personName, tr("escribe_el_nombre_y_pulsa_buscar_o"));
        AccessibilitySupport.field(personResultsLabel, personResults, tr("selecciona_el_personaje_que_aparecera_en_la"));
        AccessibilitySupport.describe(customSpecies, tr("introduce_la_denominacion_exacta_de_la_especie"));
        AccessibilitySupport.describe(preview, tr("vista_previa_grafica_del_pdf_usa_los"));
        portraitSlot.getChildren().add(portrait);
        emptyIcon.getChildren().add(Icons.create("reports", "reports-document-icon"));
        individualType.setGraphic(Icons.create("reports", "reports-action-icon"));
        listingType.setGraphic(Icons.create("students", "reports-action-icon"));
        searchPerson.setGraphic(Icons.create("search", "reports-action-icon"));
        returnFromReports.setGraphic(Icons.create("back", "reports-action-icon"));
        for (var combo : List.of(houseFilter, roleFilter, speciesFilter)) ResponsiveLayout.stylePopup(combo);
        ResponsiveLayout.stylePopup(personResults, true);
        personResults.setVisibleRowCount(8);
        reportType.selectToggle(listingType);
        houseFilter.getItems().add(ALL);
        houseFilter.getItems().addAll(MemberEligibility.houses().stream().map(CharacterProfile.House::label).toList());
        roleFilter.getItems().add(tr("todos"));
        roleFilter.getItems().addAll(java.util.Arrays.stream(MemberEligibility.Role.values()).map(MemberEligibility.Role::displayLabel).toList());
        houseFilter.setValue(ALL);
        roleFilter.setValue(tr("todos"));
        speciesFilter.setConverter(new StringConverter<>() {
            @Override public String toString(SpeciesCatalog.Entry value) {
                return value == null ? "" : SpeciesPicker.optionLabel(value);
            }
            @Override public SpeciesCatalog.Entry fromString(String text) { return null; }
        });
        speciesFilter.getItems().setAll(ALL_SPECIES);
        speciesFilter.getItems().addAll(SpeciesCatalog.options(""));
        speciesFilter.setValue(ALL_SPECIES);
        personResults.setConverter(new StringConverter<>() {
            @Override public String toString(CharacterProfile p) {
                if (p == null) return "";
                var role = MemberEligibility.Role.fromLabel(p.rol());
                var house = p.house() == CharacterProfile.House.NONE ? tr("house.none") : p.house().label();
                return p.nombre() + " · " + house + " · " + (role == null ? p.rol() : role.displayLabel());
            }
            @Override public CharacterProfile fromString(String value) { return null; }
        });
        personResults.setCellFactory(ignored -> personCell());
        personResults.setButtonCell(personCell());
        reportType.selectedToggleProperty().addListener((o, previousType, newType) -> {
            if (newType == null) {
                reportType.selectToggle(previousType);
            } else if (!filling && previousType != null) {
                clearPreview();
                updateControls();
            }
        });
        speciesFilter.valueProperty().addListener((o, a, b) -> filtersChanged());
        houseFilter.valueProperty().addListener((o, a, b) -> filtersChanged());
        roleFilter.valueProperty().addListener((o, a, b) -> filtersChanged());
        listingName.textProperty().addListener((o, a, b) -> filtersChanged());
        customSpecies.textProperty().addListener((o, a, b) -> filtersChanged());
        personName.textProperty().addListener((o, a, b) -> {
            if (filling) return;
            clearPicker();
            updateControls();
        });
        personResults.valueProperty().addListener((o, a, b) -> {
            if (filling) return;
            member = b;
            clearPreview();
            updateControls();
        });
        status.maxWidthProperty().bind(Bindings.max(0, activity.widthProperty().subtract(4)));
        status.visibleProperty().bind(status.textProperty().isNotEmpty());
        status.managedProperty().bind(status.visibleProperty());
        activity.visibleProperty().bind(progress.visibleProperty().or(status.visibleProperty()));
        activity.managedProperty().bind(activity.visibleProperty());
        configureWorkspace();
        pageImage.fitWidthProperty().bind(Bindings.createDoubleBinding(() -> {
            Image image = pageImage.getImage();
            if (image == null) return 0d;
            Insets margin = paperArea.getInsets();
            int percent = zoom.get();
            var viewport = preview.getViewportBounds();
            // Al ampliar, la barra de desplazamiento debe conservar la escala que provocó su aparición.
            double availableWidth = percent > 100 ? preview.getWidth() : viewport.getWidth();
            double availableHeight = percent > 100 ? preview.getHeight() : viewport.getHeight();
            double width = Math.max(1, availableWidth - Math.ceil(margin.getLeft()) - Math.ceil(margin.getRight()) - 1);
            double height = Math.max(1, availableHeight - Math.ceil(margin.getTop()) - Math.ceil(margin.getBottom()) - 1);
            double fitted = Math.min(width, height * image.getWidth() / image.getHeight());
            return percent == 0 ? fitted : fitted * percent / 100;
        }, preview.widthProperty(), preview.heightProperty(), paperArea.insetsProperty(),
                pageImage.imageProperty(), preview.viewportBoundsProperty(), zoom));
        updateControls();
    }

    private ListCell<CharacterProfile> personCell() {
        return new ListCell<>() {
            private final Tooltip detail = new Tooltip();

            @Override protected void updateItem(CharacterProfile person, boolean empty) {
                super.updateItem(person, empty);
                setText(empty || person == null ? null : person.nombre());
                setTextOverrun(OverrunStyle.WORD_ELLIPSIS);
                detail.setText(personResults.getConverter().toString(person));
                setTooltip(empty || person == null ? null : detail);
            }
        };
    }

    private void configureWorkspace() {
        var scale = ResponsiveLayout.scale(workspace);
        var stacked = workspace.widthProperty().divide(scale)
                .lessThan(CONFIGURATION_MIN + PANEL_GAP + PREVIEW_MIN);
        var sideWidth = Bindings.min(scale.multiply(CONFIGURATION_MAX),
                Bindings.max(scale.multiply(CONFIGURATION_MIN), workspace.widthProperty().multiply(0.35)));
        configuration.prefWidthProperty().bind(Bindings.when(stacked).then(Region.USE_COMPUTED_SIZE).otherwise(sideWidth));
        var stackedShare = Bindings.when(pageImage.imageProperty().isNull()).then(0.55).otherwise(0.44);
        configuration.maxHeightProperty().bind(Bindings.when(stacked)
                .then(workspace.heightProperty().multiply(stackedShare)).otherwise(Double.MAX_VALUE));
        Runnable updateGap = () -> {
            double gap = PANEL_GAP * scale.get();
            BorderPane.setMargin(configuration, stacked.get() ? new Insets(0, 0, gap, 0) : new Insets(0, gap, 0, 0));
        };
        scale.addListener((property, before, after) -> updateGap.run());
        stacked.subscribe(vertical -> {
            if (vertical) {
                workspace.setLeft(null);
                workspace.setTop(configuration);
            } else {
                workspace.setTop(null);
                workspace.setLeft(configuration);
            }
            updateGap.run();
        });
    }

    void open(CharacterRepository source, CharacterRepository.Query activeFilters, CharacterProfile selection,
              boolean demoMode, Runnable returnToPrevious) {
        repository = source;
        query = activeFilters;
        member = selection;
        demo = demoMode;
        listingName.setPromptText(tr("buscar_por_nombre"));
        back = returnToPrevious;
        filling = true;
        try {
            listingName.setText(activeFilters.text());
            houseFilter.setValue(activeFilters.house() == null ? ALL : activeFilters.house().label());
            roleFilter.setValue(activeFilters.role() == null ? tr("todos") : activeFilters.role().displayLabel());
            speciesFilter.getItems().setAll(ALL_SPECIES);
            speciesFilter.getItems().addAll(SpeciesCatalog.options("").stream()
                    .filter(entry -> demo || !entry.equals(SpeciesCatalog.UNSPECIFIED)).toList());
            var species = activeFilters.speciesMatch() == CharacterRepository.SpeciesMatch.UNSPECIFIED
                    ? SpeciesCatalog.UNSPECIFIED : activeFilters.species() == null ? ALL_SPECIES
                    : SpeciesCatalog.forValue(activeFilters.species());
            if (!speciesFilter.getItems().contains(species)) species = ALL_SPECIES;
            // Mantiene la búsqueda exacta de la comunidad incluso para especies fuera del catálogo.
            if (activeFilters.species() != null && activeFilters.speciesMatch() == CharacterRepository.SpeciesMatch.EXACT) {
                species = SpeciesCatalog.OTHER;
            }
            speciesFilter.setValue(species);
            customSpecies.setText(species.equals(SpeciesCatalog.OTHER) ? activeFilters.species() : "");
            clearPicker();
            member = selection;
            personName.setText(selection == null ? "" : selection.nombre());
            if (selection != null) {
                personResults.getItems().setAll(selection);
                personResults.setValue(selection);
                personCount.setText(tr("seleccion_actual"));
            }
            reportType.selectToggle(selection == null ? listingType : individualType);
        } finally { filling = false; }
        setShown(demoLabel, demo);
        setShown(returnFromReports, back != null);
        filtersChanged();
        updateControls();
    }

    private CharacterRepository.Query listingQuery() {
        var house = MemberEligibility.houses().stream().filter(h -> h.label().equals(houseFilter.getValue()))
                .findFirst().orElse(null);
        var species = speciesFilter.getValue();
        if (species == null) species = ALL_SPECIES;
        var match = CharacterRepository.SpeciesMatch.EXACT;
        String value = species.english();
        if (species.equals(SpeciesCatalog.OTHER)) value = SpeciesCatalog.exactSearchValue(customSpecies.getText());
        else if (species.equals(SpeciesCatalog.UNSPECIFIED)) match = CharacterRepository.SpeciesMatch.UNSPECIFIED;
        else if (!species.equals(ALL_SPECIES)) match = CharacterRepository.SpeciesMatch.CATALOG;
        return new CharacterRepository.Query(listingName.getText(), house,
                MemberEligibility.Role.fromDisplayLabel(roleFilter.getValue()), 0, 100, List.of(), value, match);
    }

    private void filtersChanged() {
        if (filling) return;
        if (listingType.isSelected()) clearPreview();
        setShown(customSpecies, SpeciesCatalog.OTHER.equals(speciesFilter.getValue()));
        try {
            query = listingQuery();
            filters.setText(tr("filtros_activos") + ReportData.filters(query, es.legadoescamado.anuario.config.Texts.bundle()));
        } catch (IllegalArgumentException incomplete) {
            query = null;
            filters.setText(tr("introduce_una_especie_concreta_para_generar_el"));
        }
        updateControls();
    }

    @FXML private void clearListingFilters() {
        filling = true;
        try {
            listingName.clear(); houseFilter.setValue(ALL); roleFilter.setValue(tr("todos"));
            speciesFilter.setValue(ALL_SPECIES); customSpecies.clear();
        } finally { filling = false; }
        filtersChanged();
    }

    private void clearPicker() {
        clearPreview();
        boolean wasFilling = filling;
        filling = true;
        try {
            member = null;
            personResults.getSelectionModel().clearSelection();
            personResults.setValue(null);
            personResults.getItems().clear();
            pickerPage = 0;
            pickerTotal = 0;
            personCount.setText(tr("busca_por_nombre_o_deja_vacio_para"));
        } finally { filling = wasFilling; }
    }

    @FXML private void findPerson() { findPersonPage(0); }
    @FXML private void previousPersonPage() { if (pickerPage > 0) findPersonPage(pickerPage - 1); }
    @FXML private void nextPersonPage() {
        if ((long) (pickerPage + 1) * PICKER_PAGE_SIZE < pickerTotal) findPersonPage(pickerPage + 1);
    }

    private void findPersonPage(int index) { findPersonPage(index, null); }

    private void findPersonPage(int index, CharacterProfile keep) {
        if (operation != null || repository == null) return;
        clearPicker();
        var criteria = new CharacterRepository.Query(personName.getText(), null, null, index,
                PICKER_PAGE_SIZE, List.of(new CharacterRepository.Sort(CharacterRepository.Field.NAME, true)));
        var source = repository;
        run(new Task<CharacterRepository.Page>() {
            @Override protected CharacterRepository.Page call() throws Exception {
                var pending = source.searchMembers(criteria).toCompletableFuture();
                try { return pending.get(); }
                catch (InterruptedException stopped) { pending.cancel(true); throw stopped; }
            }
        }, tr("buscando_personajes"), result -> {
            pickerPage = index;
            pickerTotal = result.total();
            personResults.getItems().setAll(result.items());
            if (keep != null) result.items().stream().filter(item -> item.id().equals(keep.id())).findFirst()
                    .ifPresent(personResults.getSelectionModel()::select);
            else if (result.items().size() == 1) personResults.getSelectionModel().selectFirst();
            personCount.setText(result.items().isEmpty() ? tr("no_hay_coincidencias")
                    : (index * PICKER_PAGE_SIZE + 1) + "–" + (index * PICKER_PAGE_SIZE + result.items().size())
                    + tr("de") + pickerTotal + tr("personajes"));
        }, tr("no_se_pudo_buscar_personajes"));
    }

    private boolean refreshPending;

    void reloadMembers() {
        if (operation != null) { refreshPending = true; return; }
        clearPreview();
        var previous = member;
        if (!personResults.getItems().isEmpty()) findPersonPage(pickerPage, previous);
        else if (previous != null) repository.findById(previous.id()).whenComplete((result, error) ->
                javafx.application.Platform.runLater(() -> {
                    if (member == previous && error == null) {
                        member = result.orElse(null);
                        updateControls();
                    }
                }));
    }

    void deactivate() {
        refreshPending = false;
        if (operation != null) {
            var task = operation;
            operation = null;
            status.textProperty().unbind();
            task.cancel();
        }
        clearPreview();
        member = null;
        status.setText("");
        updateControls();
    }

    @FXML
    private void generateListing() {
        if (operation != null || repository == null || query == null) return;
        clearPreview();
        var source = new ReportPreparation(repository);
        var activeFilters = query;
        var demoMode = demo;
        run(new Task<ReportPdf>() {
            @Override
            protected ReportPdf call() throws Exception {
                var members = source.listing(activeFilters, this::updateMessage);
                if (members.isEmpty()) return null;
                updateMessage(tr("generando_informe"));
                return jasper.listing(members, ReportData.filters(activeFilters), demoMode);
            }
        }, tr("recuperando_personajes"), pdf -> {
            if (pdf == null) status.setText(tr("no_hay_personajes_que_coincidan_con_los"));
            else showDocument(pdf, false);
        }, tr("no_se_pudo_generar_el_listado"));
    }

    @FXML
    void generateIndividual() {
        if (operation != null || member == null) return;
        clearPreview();
        var source = new ReportPreparation(repository);
        var id = member.id();
        var demoMode = demo;
        run(new Task<Individual>() {
            @Override
            protected Individual call() throws Exception {
                var data = source.individual(id);
                updateMessage(tr("recuperando_la_fotografia_de_perfil"));
                var photo = ReportPhoto.load(data.profile(), demoMode);
                if (photo.failed()) return new Individual(data, null);
                updateMessage(tr("generando_informe"));
                return new Individual(data, jasper.individual(data, photo.image(), demoMode));
            }
        }, tr("recuperando_la_ficha_vigente"), result -> {
            if (result.pdf() != null) {
                showDocument(result.pdf(), false);
            } else {
                status.setText(tr("no_se_pudo_recuperar_la_fotografia_de"));
                ConfirmationDialog.ask(individual, new ConfirmationDialog.Spec(tr("fotografia_no_disponible"),
                        tr("no_se_pudo_recuperar_la_fotografia_de_2") + result.data().getName()
                                + tr("puedes_generar_y_exportar_la_ficha_sin"),
                        "reports", null, List.of(), ConfirmationDialog.Kind.WARNING, tr("continuar_sin_foto")),
                        () -> generateWithoutPhoto(result.data(), demoMode));
            }
        }, tr("no_se_pudo_generar_la_ficha_individual"));
    }

    private void generateWithoutPhoto(ReportData.Member data, boolean demoMode) {
        run(new Task<ReportPdf>() {
            @Override
            protected ReportPdf call() throws Exception {
                return jasper.individual(data, null, demoMode);
            }
        }, tr("generando_informe_sin_fotografia"), pdf -> showDocument(pdf, true), tr("no_se_pudo_generar_la_ficha_individual"));
    }

    private void showDocument(ReportPdf pdf, boolean omitted) {
        document = pdf;
        zoom.set(0);
        photoOmitted = omitted;
        renderPage(0);
    }

    private void renderPage(int index) {
        var pdf = document;
        run(new Task<Image>() {
            @Override
            protected Image call() throws Exception {
                var image = new Image(new ByteArrayInputStream(pdf.previewPage(index)));
                if (image.isError()) throw new java.io.IOException(tr("no_se_pudo_decodificar_la_vista_previa"), image.getException());
                return image;
            }
        }, tr("preparando_vista_previa"), image -> {
            page = index;
            pageImage.setImage(image);
            pageImage.setAccessibleText(tr("vista_previa_del_informe_pagina") + (index + 1) + tr("de") + pdf.pages());
            preview.setHvalue(0.5);
            preview.setVvalue(0);
            status.setText(photoOmitted ? tr("ficha_generada_sin_fotografia_de_perfil") : "");
        }, tr("no_se_pudo_mostrar_la_pagina_del"));
    }

    @FXML private void previousPage() { if (operation == null && page > 0) renderPage(page - 1); }
    @FXML private void nextPage() { if (operation == null && document != null && page + 1 < document.pages()) renderPage(page + 1); }
    @FXML private void zoomOut() { setZoom((zoom.get() == 0 ? 100 : zoom.get()) - 25); }
    @FXML private void zoomIn() { setZoom((zoom.get() == 0 ? 100 : zoom.get()) + 25); }
    @FXML private void fitPage() { setZoom(0); }
    @FXML private void goBack() { if (back != null) back.run(); }

    private void setZoom(int percent) {
        zoom.set(percent);
        updateControls();
    }

    @FXML
    private void closePreview() {
        clearPreview();
        status.setText("");
        updateControls();
    }

    private void clearPreview() {
        document = null;
        page = 0;
        pageImage.setImage(null);
        pageImage.setAccessibleText(null);
    }

    @FXML
    private void exportPdf() {
        if (operation != null || document == null) return;
        var chooser = new FileChooser();
        chooser.setTitle(tr("exportar_informe_pdf"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("documento_pdf"), "*.pdf"));
        chooser.setInitialFileName(document.filename());
        var chosen = chooser.showSaveDialog(export.getScene().getWindow());
        if (chosen != null) exportTo(chosen.toPath());
    }

    void exportTo(Path file) {
        if (operation != null || document == null) return;
        var destination = ReportPdf.withExtension(file);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            ConfirmationDialog.ask(export, new ConfirmationDialog.Spec(tr("sobrescribir_pdf"),
                    tr("el_archivo") + destination.getFileName() + tr("se_sustituira_por_el_informe_de_la"),
                    "reports", null, List.of(), ConfirmationDialog.Kind.WARNING, tr("sobrescribir")),
                    () -> writePdf(destination, true));
        } else {
            writePdf(destination, false);
        }
    }

    @FXML private Button exportCsv;
    @FXML private Label csvStatus;
    @FXML private ProgressIndicator csvProgress;
    private es.legadoescamado.anuario.api.Transfers transfers;
    private boolean downloading;

    void configureCsv(es.legadoescamado.anuario.api.Transfers service) {
        transfers = service;
        exportCsv.setGraphic(Icons.create("reports", "reports-action-icon"));
        exportCsv.setDisable(demo || downloading || service == null);
        if (demo) csvStatus.setText(tr("csv_disponible_solo_con_fastapi"));
    }

    @FXML private void chooseCsv() {
        var chooser = new FileChooser();
        chooser.setTitle(tr("exportar_csv"));
        chooser.setInitialFileName("personajes.csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("archivo_csv"), "*.csv"));
        var file = chooser.showSaveDialog(exportCsv.getScene().getWindow());
        saveCsv(file == null ? null : file.toPath());
    }

    void saveCsv(Path file) {
        if (file == null) { csvStatus.setText(tr("exportacion_cancelada")); return; }
        Path target = file.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")
                ? file : Path.of(file + ".csv");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            ConfirmationDialog.ask(exportCsv, new ConfirmationDialog.Spec(tr("sobrescribir_csv"),
                    tr("se_sustituira") + target.getFileName() + tr("por_el_anuario_completo"),
                    "reports", null, List.of(), ConfirmationDialog.Kind.WARNING, tr("sobrescribir")),
                    () -> downloadCsv(target, true));
        } else downloadCsv(target, false);
    }

    private void downloadCsv(Path target, boolean replace) {
        if (demo || downloading || transfers == null) return;
        downloading = true;
        exportCsv.setDisable(true);
        setShown(csvProgress, true);
        csvStatus.setText(tr("descargando"));
        transfers.csv(target, replace).whenComplete((saved, error) -> javafx.application.Platform.runLater(() -> {
            downloading = false;
            exportCsv.setDisable(demo);
            setShown(csvProgress, false);
            var cause = error == null ? null : es.legadoescamado.anuario.api.ApiFailure.cause(error);
            csvStatus.setText(error == null ? tr("csv_exportado_a") + saved
                    : cause instanceof IllegalStateException && String.valueOf(cause.getMessage()).startsWith("Error HTTP")
                    ? cause.getMessage() : tr("no_se_pudo_descargar_o_guardar_el"));
        }));
    }

    private void writePdf(Path destination, boolean replace) {
        var pdf = document;
        run(new Task<Void>() {
            @Override
            protected Void call() throws Exception {
                pdf.export(destination, replace);
                AppLog.info("ReportsController", "PDF exportado");
                return null;
            }
        }, tr("exportando_pdf"), ignored -> status.setText(tr("pdf_exportado") + destination.getFileName()),
                tr("no_se_pudo_escribir_el_pdf_comprueba"));
    }

    @FXML
    private void cancelOperation() {
        if (operation != null) operation.cancel();
    }

    // Solo una tarea puede controlar el progreso y actualizar la vista al terminar.
    private <T> void run(Task<T> task, String initial, Consumer<T> success, String failureText) {
        if (operation != null) return;
        operation = task;
        status.textProperty().bind(Bindings.when(task.messageProperty().isEmpty())
                .then(initial).otherwise(task.messageProperty()));
        task.setOnSucceeded(event -> {
            if (finish(task)) {
                success.accept(task.getValue());
                updateControls();
            }
        });
        task.setOnFailed(event -> {
            if (finish(task)) {
                var failure = task.getException();
                AppLog.event(Level.SEVERE, "ReportsController", "Error en la operación de informe", failure);
                status.setText(explain(failure, failureText));
                updateControls();
            }
        });
        task.setOnCancelled(event -> {
            if (finish(task)) {
                status.setText(tr("operacion_cancelada"));
                updateControls();
            }
        });
        updateControls();
        Thread.ofVirtual().name("anuario-informes").start(task);
    }

    private boolean finish(Task<?> task) {
        if (operation != task) return false;
        operation = null;
        if (refreshPending) {
            refreshPending = false;
            javafx.application.Platform.runLater(this::reloadMembers);
        }
        status.textProperty().unbind();
        status.setText("");
        return true;
    }

    private void updateControls() {
        boolean busy = operation != null;
        boolean shown = pageImage.getImage() != null;
        boolean individualMode = individualType.isSelected();
        format.setText(individualMode ? tr("a4_vertical") : tr("a4_horizontal"));
        setShown(listingOptions, !individualMode);
        setShown(individualOptions, individualMode);
        refreshMemberCard(individualMode ? member : null);
        selectionForm.setDisable(busy);
        listing.setDisable(busy || repository == null || query == null);
        individual.setDisable(busy || repository == null || member == null);
        searchPerson.setDisable(busy || repository == null);
        personResults.setDisable(busy || personResults.getItems().isEmpty());
        personPrevious.setDisable(busy || pickerPage == 0);
        personNext.setDisable(busy || (long) (pickerPage + 1) * PICKER_PAGE_SIZE >= pickerTotal);
        setShown(progress, busy);
        setShown(cancel, busy);
        setShown(preview, shown);
        int percent = zoom.get();
        var scrollPolicy = percent > 100 ? ScrollPane.ScrollBarPolicy.AS_NEEDED : ScrollPane.ScrollBarPolicy.NEVER;
        preview.setHbarPolicy(scrollPolicy);
        preview.setVbarPolicy(scrollPolicy);
        setShown(emptyPreview, !shown);
        setShown(previewToolbar, document != null);
        setShown(export, shown);
        previous.setDisable(busy || page == 0);
        next.setDisable(busy || document == null || page + 1 >= document.pages());
        smaller.setDisable(busy || percent == 50);
        larger.setDisable(busy || percent == 175);
        fit.setDisable(busy || percent == 0);
        export.setDisable(busy);
        setShown(closePreview, document != null);
        closePreview.setDisable(busy);
        pageNumber.setText(shown ? tr("pagina") + (page + 1) + tr("de") + document.pages()
                + " · " + (percent == 0 ? tr("ajustado") : percent + " %") : "");
    }

    private void refreshMemberCard(CharacterProfile value) {
        setShown(memberCard, value != null);
        if (java.util.Objects.equals(displayedMember, value)) return;
        displayedMember = value;
        portrait.clear();
        if (value == null) return;
        selected.setText(value.nombre());
        selectedHouse.setText(value.house().label());
        selectedHouse.getStyleClass().setAll("label", "house-label", StudentPortrait.houseStyle(value.house()));
        selectedDetails.setText(value.rol() + " · " + SpeciesPicker.display(value.especie()));
        portrait.show(value, StudentPortrait.image(value.fotografia(), 160, demo));
    }

    private static void setShown(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private static String explain(Throwable failure, String fallback) {
        String context = fallback;
        if (failure instanceof ReportPreparation.Unavailable report) {
            if (report.getCause() == null) return report.getMessage();
            context = report.getMessage();
            failure = report.getCause();
        }
        if (failure instanceof ExecutionException) failure = failure.getCause();
        var issue = ApiFailure.serviceIssue(failure);
        if (issue.isPresent()) {
            var info = issue.get();
            return context + " " + info.detail()
                    + (info.requestId().isEmpty() ? "" : tr("referencia_de_peticion_2") + info.requestId());
        }
        return switch (ApiFailure.cause(failure)) {
            case ApiFailure.ResponseException response -> context + " " + response.failure().diagnostic();
            case ApiClient.ProtocolFailure protocol -> context + " " + protocol.getMessage();
            case JasperReportsService.TemplateFailure template -> template.getMessage();
            case FileAlreadyExistsException ignored -> tr("el_archivo_ya_existe_vuelve_a_exportar");
            default -> context;
        };
    }

    private record Individual(ReportData.Member data, ReportPdf pdf) {}
}
