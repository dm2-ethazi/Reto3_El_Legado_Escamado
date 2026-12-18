package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MagicRepository;
import es.legadoescamado.anuario.characters.LocationRepository;
import es.legadoescamado.anuario.characters.MediaRepository;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.CharacterRepository.Field;
import es.legadoescamado.anuario.characters.CharacterRepository.SpeciesMatch;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.MemberEligibility.Role;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ConstrainedColumnResizeBase;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;

import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.stream.IntStream;

import static es.legadoescamado.anuario.ui.StudentDetailController.setShown;
import static es.legadoescamado.anuario.ui.StudentPortrait.houseStyle;

/** Coordina los filtros y la paginación de la comunidad con la apertura, edición y eliminación de fichas. */
public final class StudentsController {
    private static final double ACTION_COLUMN_WIDTH = 96;
    private final SpeciesCatalog.Entry ALL_SPECIES =
            new SpeciesCatalog.Entry("all", tr("todas_las_especies"), null, List.of());
    private final String CUSTOM_SPECIES_HINT = tr("introduce_una_denominacion_exacta_y_pulsa_aplicar");
    private final PauseTransition searchDelay = new PauseTransition(Duration.millis(220));
    private final ToggleGroup filters = new ToggleGroup();
    private final Map<String, Image> photos = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) { return size() > 64; }
    };

    @FXML private TextField search;
    @FXML private StackPane searchBox;
    @FXML private FlowPane houses;
    @FXML private Label demoNotice, empty, resultCount, pageCount, actionNotice;
    @FXML private Label listingHeading, listingDescription;
    @FXML private Button previous, next, retry, create;
    @FXML private ComboBox<Integer> page, pageSize;
    @FXML private ComboBox<String> roleFilter;
    @FXML private VBox speciesCustomControls;
    @FXML private TextField customSpeciesFilter;
    @FXML private Label speciesFilterMessage;
    @FXML private TableView<CharacterProfile> table;
    @FXML private TableColumn<CharacterProfile, CharacterProfile> name, actions;
    @FXML private TableColumn<CharacterProfile, House> house;
    @FXML private TableColumn<CharacterProfile, String> species, roleColumn;
    @FXML private VBox listingContent;
    @FXML private StackPane listing, students;
    @FXML private ContentStatusController listingStatusController;
    @FXML private Node detail;
    @FXML private StudentDetailController detailController;

    private CharacterRepository repository;
    private int pageIndex;
    private int pages;
    private long request;
    private java.util.concurrent.CompletableFuture<CharacterRepository.Page> pendingListing;
    private long detailRequest;
    private boolean updatingPages;
    private boolean updatingFilters;
    private SpeciesComboBox speciesFilter;
    private String speciesValue;
    private SpeciesMatch speciesMatch = SpeciesMatch.EXACT;
    private boolean mediaPicker;
    private boolean readingMemberForEdit;
    private boolean deletingMember;
    private StudentForm activeForm;
    private final ReadOnlyStringWrapper sectionTitle = new ReadOnlyStringWrapper(tr("comunidad_educativa"));

    ReadOnlyStringProperty sectionTitleProperty() {
        return sectionTitle.getReadOnlyProperty();
    }

    @FXML
    private void initialize() {
        setShown(detail, false);
        AccessibilitySupport.describe(search, tr("busca_por_nombre_los_resultados_se_actualizan"));
        AccessibilitySupport.describe(roleFilter, tr("selecciona_un_rol_o_todos_los_roles"));
        AccessibilitySupport.describe(customSpeciesFilter, tr("escribe_la_denominacion_exacta_y_pulsa_aplicar"));
        AccessibilitySupport.describe(table, tr("usa_las_flechas_para_seleccionar_un_miembro"));
        AccessibilitySupport.describe(page, tr("selecciona_una_pagina_del_resultado_filtrado"));
        AccessibilitySupport.describe(pageSize, tr("selecciona_cuantos_miembros_se_muestran_por_pagina"));
        var searchIcon = Icons.create("search", "students-search-icon");
        StackPane.setAlignment(searchIcon, Pos.CENTER_LEFT);
        searchBox.getChildren().add(searchIcon);
        var all = addHouseFilter(tr("todas"), null);
        for (House value : MemberEligibility.houses()) {
            addHouseFilter(value.label(), value);
        }
        houses.getChildren().remove(roleFilter);
        houses.getChildren().add(roleFilter);
        speciesFilter = new SpeciesComboBox(text -> {
            var entries = new java.util.ArrayList<>(SpeciesCatalog.options(text));
            entries.addFirst(ALL_SPECIES);
            return entries;
        }, entry -> !entry.equals(SpeciesCatalog.UNSPECIFIED) || demoNotice.isVisible());
        speciesFilter.setId("speciesFilter");
        speciesFilter.getStyleClass().add("species-filter");
        speciesFilter.setAccessibleText(tr("filtrar_por_especie"));
        speciesFilter.choose(ALL_SPECIES);
        speciesFilter.choiceProperty().addListener((property, before, selected) -> changeSpecies(selected));
        houses.getChildren().add(speciesFilter);
        customSpeciesFilter.textProperty().addListener((property, before, text) ->
                speciesFilterMessage.setText(CUSTOM_SPECIES_HINT));
        all.setSelected(true);
        roleFilter.getItems().add(tr("todos_los_roles"));
        for (Role role : Role.values()) roleFilter.getItems().add(role.displayLabel());
        roleFilter.getSelectionModel().selectFirst();
        roleFilter.valueProperty().addListener((property, before, selected) -> resetPage());
        filters.selectedToggleProperty().addListener((property, before, selected) -> {
            if (selected == null) {
                filters.selectToggle(before);
            } else if (selected != before) {
                resetPage();
            }
        });
        pageSize.getItems().setAll(5, 10, 20);
        pageSize.setValue(10);
        pageSize.valueProperty().addListener((property, before, selected) -> resetPage());
        page.valueProperty().addListener((property, before, selected) -> {
            if (!updatingPages && selected != null) {
                pageIndex = selected - 1;
                loadPage();
            }
        });
        searchDelay.setOnFinished(event -> loadPage());
        search.textProperty().addListener((property, before, value) -> {
            if (updatingFilters) return;
            pageIndex = 0;
            request++;
            if (pendingListing != null) pendingListing.cancel(true);
            showLoading();
            searchDelay.playFromStart();
        });
        retry.managedProperty().bind(retry.visibleProperty());
        demoNotice.managedProperty().bind(demoNotice.visibleProperty());
        actionNotice.managedProperty().bind(actionNotice.visibleProperty());
        configureColumns();
    }

    void open(CharacterRepository source, boolean demo) {
        open(source, demo, null);
    }

    void open(CharacterRepository source, boolean demo, java.util.function.Consumer<CharacterProfile> report) {
        repository = source;
        detailController.onReport(report);
        if (!demo) {
            // Conserva el orden del servidor hasta que el usuario elija una columna.
            table.getSortOrder().clear();
        }
        demoNotice.setVisible(demo);
        String filterHelp = demo ? tr("filtra_por_las_categorias_del_catalogo_o")
                : tr("fastapi_busca_la_denominacion_exacta_del_catalogo");
        speciesFilter.setAccessibleHelp(filterHelp);
        speciesFilter.setTooltip(new Tooltip(filterHelp));
        detailController.configure(demo,
                source instanceof MagicRepository magic ? magic : null,
                source instanceof LocationRepository locations ? locations : null,
                this::closeDetail, student -> openForm(student, true), this::deleteFromDetail,
                source instanceof MediaRepository media ? media : null, saved -> {
                    if (detail.isVisible()) sectionTitle.set(tr("ficha") + saved.nombre());
                    loadPage();
                });
        detail.visibleProperty().addListener((p, o, n) -> detailController.setMediaVisible(n && students.isVisible()));
        students.visibleProperty().addListener((p, o, n) -> detailController.setMediaVisible(n && detail.isVisible()));
        loadPage();
    }

    CharacterRepository repository() { return repository; }

    CharacterProfile reportSelection() {
        return detail.isVisible() ? detailController.reportSelection() : table.getSelectionModel().getSelectedItem();
    }

    CharacterRepository.Query reportFilters() {
        return listingQuery(List.of());
    }

    private CharacterRepository.Query listingQuery(List<CharacterRepository.Sort> order) {
        return new CharacterRepository.Query(search.getText(),
                (House) filters.getSelectedToggle().getUserData(), Role.fromDisplayLabel(roleFilter.getValue()),
                pageIndex, pageSize.getValue(), order, speciesValue, speciesMatch);
    }

    void refreshApiSource() {
        if (demoNotice.isVisible()) return;
        if (detail.isVisible()) closeDetail();
        else detailRequest++;
        pageIndex = 0;
        photos.clear();
        table.getItems().clear();
        restoreListing();
        loadPage();
    }

    private static String apiError(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        if (failure instanceof es.legadoescamado.anuario.api.ApiFailure.ResponseException response) {
            return response.failure().diagnostic();
        }
        if (failure instanceof IllegalStateException || failure instanceof IllegalArgumentException) {
            return failure.getMessage();
        }
        return tr("no_se_pudo_completar_la_consulta_a");
    }

    void setMediaPicker(boolean enabled) {
        if (mediaPicker == enabled) return;
        if (enabled && detail.isVisible()) {
            detailController.leaveMagic(() -> { updateListingMode(true); closeDetail(); });
        } else {
            updateListingMode(enabled);
            if (listing.isVisible()) sectionTitle.set(listingTitle());
        }
    }

    private void updateListingMode(boolean enabled) {
        mediaPicker = enabled;
        listingHeading.setText(listingTitle());
        listingDescription.setText(enabled ? tr("selecciona_un_miembro_para_ver_sus_fotos")
                : tr("consulta_el_anuario_de_hogwarts"));
    }

    private String listingTitle() { return mediaPicker ? tr("multimedia") : tr("comunidad_educativa"); }

    boolean closeMediaViewer() { return detailController.closeMediaViewer(); }

    boolean downloadFromViewer() { return detail.isVisible() && detailController.downloadFromViewer(); }

    boolean deleteViewerItem() { return detail.isVisible() && detailController.deleteViewerItem(); }

    boolean editSelectedMember() {
        var member = table.getSelectionModel().getSelectedItem();
        if (member == null || !listingContent.isVisible() || !listing.isVisible() || table.isDisabled()) return false;
        editFromList(member);
        return true;
    }

    boolean deleteSelectedMember() {
        var member = table.getSelectionModel().getSelectedItem();
        if (member == null || !listingContent.isVisible() || !listing.isVisible() || table.isDisabled()) return false;
        confirmDelete(member, false);
        return true;
    }

    private boolean pendingRefresh;

    void updateYearbook() {
        photos.clear();
        pendingRefresh = activeForm != null;
        if (pendingRefresh) return;
        loadPage();
        if (detail.isVisible()) refreshDisplayedData();
    }

    boolean refreshDisplayedData() {
        if (activeForm != null) return false;
        if (listing.isVisible()) {
            loadPage();
            return true;
        }
        return detail.isVisible() && detailController.refreshDisplayedData(() -> {
            var member = detailController.reportSelection();
            if (member != null) openDetail(member.id());
        });
    }

    void stopMedia() { detailController.setMediaVisible(false); }

    private ToggleButton addHouseFilter(String text, House value) {
        var button = new ToggleButton(text);
        button.setToggleGroup(filters);
        button.setUserData(value);
        button.getStyleClass().add("house-filter");
        if (value != null) {
            var dot = new Region();
            dot.getStyleClass().add("house-dot");
            button.getStyleClass().add(houseStyle(value));
            button.setGraphic(dot);
        }
        houses.getChildren().add(button);
        return button;
    }

    private void configureColumns() {
        for (var combo : List.of(roleFilter, page, pageSize)) ResponsiveLayout.stylePopup(combo);
        name.setUserData(Field.NAME);
        house.setUserData(Field.HOUSE);
        species.setUserData(Field.SPECIES);
        roleColumn.setUserData(Field.ROLE);
        name.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue()));
        actions.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue()));
        house.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue().house()));
        species.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(SpeciesPicker.display(row.getValue().especie())));
        roleColumn.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue().rol()));
        species.setCellFactory(column -> wrappingCell("species-value"));
        roleColumn.setCellFactory(column -> singleLineRoleCell());
        configureMemberColumns();
    }

    private TableCell<CharacterProfile, String> wrappingCell(String styleClass) {
        return new TableCell<>() {
            private final TableWordLines value = new TableWordLines(styleClass);
            private final Tooltip tooltip = new Tooltip();

            {
                value.prefWidthProperty().bind(Bindings.max(0, widthProperty().subtract(
                        Bindings.createDoubleBinding(() -> getInsets().getLeft() + getInsets().getRight(),
                                insetsProperty()))));
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                value.setText(empty ? null : item);
                tooltip.setText(item);
                setTooltip(empty || item == null ? null : tooltip);
                setAccessibleText(empty ? null : item);
                setGraphic(empty ? null : value);
            }
        };
    }

    /** Evita dividir las palabras del cargo al estrechar la ventana. */
    private TableCell<CharacterProfile, String> singleLineRoleCell() {
        return new TableCell<>() {
            private final Label value = new Label();
            private final Tooltip tooltip = new Tooltip();

            {
                value.getStyleClass().add("role-value");
                value.setWrapText(false);
                value.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
                value.setMinWidth(0);
                value.maxWidthProperty().bind(Bindings.max(0, widthProperty().subtract(
                        Bindings.createDoubleBinding(() -> getInsets().getLeft() + getInsets().getRight(),
                                insetsProperty()))));
                value.setMouseTransparent(true);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                String label = empty ? null : item;
                value.setText(label);
                setAccessibleText(label);
                setGraphic(label == null ? null : value);
                tooltip.setText(label);
                setTooltip(label == null ? null : tooltip);
            }
        };
    }

    private void configureMemberColumns() {
        name.setCellFactory(column -> new NameCell());
        actions.setCellFactory(column -> new ActionCell());
        house.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();
            {
                badge.setMouseTransparent(true);
                badge.setMinWidth(Region.USE_PREF_SIZE);
            }

            @Override
            protected void updateItem(House item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    badge.setText(item.label());
                    badge.getStyleClass().setAll("label", "house-label", houseStyle(item));
                    setGraphic(badge);
                }
            }
        });
        for (var column : List.of(name, house, species, roleColumn, actions)) {
            column.setMinWidth(0);
            column.setResizable(false);
        }
        var sizing = new MemberColumnLayout();
        table.setColumnResizePolicy(sizing);
        sizing.density.addListener((property, before, after) ->
                sizing.call(new TableView.ResizeFeatures<>(table, null, 0.0)));
        table.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        table.getSelectionModel().setCellSelectionEnabled(false);
        table.setRowFactory(view -> {
            var row = new TableRow<CharacterProfile>();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY
                        && event.getClickCount() == 2 && !isActionButton(event.getTarget(), row)) {
                    openDetail(row.getItem().id());
                    event.consume();
                }
            });
            return row;
        });
        table.setOnKeyPressed(event -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER && selected != null && event.getTarget() == table) {
                openDetail(selected.id());
                event.consume();
            }
        });
        table.setSortPolicy(view -> {
            if (repository != null) {
                // Espera a que TableView termine de ordenar antes de borrar la selección.
                long beforeSort = request;
                Platform.runLater(() -> {
                    if (beforeSort == request) resetPage();
                });
            }
            return true;
        });
        table.getSortOrder().add(name);
    }

    private static boolean isActionButton(Object target, TableRow<?> row) {
        for (Node node = target instanceof Node element ? element : null; node != null && node != row;
             node = node.getParent()) {
            if (node instanceof Button) {
                return true;
            }
        }
        return false;
    }

    @FXML
    private void clearFilters() {
        updatingFilters = true;
        try {
            search.clear();
            roleFilter.getSelectionModel().selectFirst();
            filters.selectToggle(filters.getToggles().getFirst());
            speciesFilter.choose(ALL_SPECIES);
            customSpeciesFilter.clear();
        } finally {
            updatingFilters = false;
        }
        resetPage();
        search.requestFocus();
    }

    private void changeSpecies(SpeciesCatalog.Entry selected) {
        boolean custom = selected.equals(SpeciesCatalog.OTHER);
        setShown(speciesCustomControls, custom);
        if (custom) {
            speciesFilterMessage.setText(CUSTOM_SPECIES_HINT);
            return;
        }
        var match = selected.equals(SpeciesCatalog.UNSPECIFIED) ? SpeciesMatch.UNSPECIFIED
                : selected.equals(ALL_SPECIES) ? SpeciesMatch.EXACT : SpeciesMatch.CATALOG;
        applySpecies(selected.english(), match);
    }

    @FXML
    private void applyCustomSpecies() {
        if (!speciesFilter.choice().equals(SpeciesCatalog.OTHER)) return;
        try {
            String value = SpeciesCatalog.exactSearchValue(customSpeciesFilter.getText());
            speciesFilterMessage.setText(tr("especie_aplicada") + value);
            applySpecies(value, SpeciesMatch.EXACT);
        } catch (IllegalArgumentException error) {
            speciesFilterMessage.setText(error.getMessage());
        }
    }

    private void applySpecies(String value, SpeciesMatch match) {
        if (Objects.equals(speciesValue, value) && speciesMatch == match) return;
        speciesValue = value;
        speciesMatch = match;
        resetPage();
    }

    private void resetPage() {
        if (updatingFilters) return;
        pageIndex = 0;
        loadPage();
    }

    @FXML
    private void previousPage() {
        pageIndex--;
        loadPage();
    }

    @FXML
    private void nextPage() {
        pageIndex++;
        loadPage();
    }

    @FXML
    private void loadPage() {
        loadPage(null);
    }

    private void loadPage(String notice) {
        searchDelay.stop();
        long sequence = ++request;
        if (pendingListing != null) pendingListing.cancel(true);
        var selectedBefore = table.getSelectionModel().getSelectedItem();
        showLoading();
        var order = table.getSortOrder().stream()
                .map(column -> new CharacterRepository.Sort((Field) column.getUserData(),
                        column.getSortType() == TableColumn.SortType.ASCENDING))
                .toList();
        var query = listingQuery(order);
        pendingListing = repository.searchMembers(query).toCompletableFuture();
        pendingListing.whenComplete((result, failure) -> Platform.runLater(() -> {
            // Un cambio de página o de filtros puede dejar obsoleta la respuesta anterior.
            if (sequence != request) {
                return;
            }
            if (failure == null) {
                if (!showPage(result, query)) {
                    loadPage(notice);
                    return;
                }
                if (selectedBefore != null) table.getItems().stream()
                        .filter(item -> item.id().equals(selectedBefore.id())).findFirst()
                        .ifPresent(table.getSelectionModel()::select);
            } else {
                var cause = ApiFailure.cause(failure);
                boolean pending = cause instanceof UnsupportedOperationException;
                resultCount.setText(tr("listado_no_disponible"));
                var issue = ApiFailure.serviceIssue(cause);
                if (!demoNotice.isVisible() && issue.isPresent()) {
                    showListingUnavailable(issue.orElseThrow(), () -> {
                        if (sequence == request) loadPage(notice);
                    });
                    return;
                }
                restoreListing();
                empty.setText(pending ? tr("el_listado_de_fastapi_aun_no_esta")
                        : demoNotice.isVisible() ? tr("no_se_pudo_cargar_el_listado_de")
                        : apiError(failure));
                if (table.getItems().isEmpty()) updatePages(0);
                else resultCount.setText(tr("listado_no_actualizado_datos_anteriores"));
                retry.setVisible(!pending);
            }
            if (notice != null) {
                actionNotice.setText(notice);
                actionNotice.setVisible(true);
            }
        }));
    }

    private void showLoading() {
        retry.setVisible(false);
        actionNotice.setVisible(false);
        setPagingDisabled(true);
        table.getSelectionModel().clearSelection();
        if (demoNotice.isVisible()) table.getItems().clear();
        empty.setText(tr("cargando_miembros"));
        resultCount.setText(table.getItems().isEmpty() ? tr("cargando") : tr("actualizando_datos_anteriores"));
        if (!listingContent.isVisible()) listingStatusController.showLoading(tr("reconectando"));
    }

    private void showListingUnavailable(ApiFailure.ServiceIssue issue, Runnable reload) {
        setShown(listingContent, false);
        listingStatusController.showUnavailable(issue, reload);
    }

    private void restoreListing() {
        listingStatusController.hide();
        setShown(listingContent, true);
    }

    private boolean showPage(CharacterRepository.Page result, CharacterRepository.Query query) {
        int total = result.total();
        int totalPages = total == 0 ? 0 : 1 + (total - 1) / query.size();
        if (pageIndex >= Math.max(1, totalPages)) {
            pageIndex = Math.max(0, totalPages - 1);
            return false;
        }
        boolean filtered = !query.text().isEmpty() || query.role() != null || query.hasSpeciesFilter()
                || query.house() != null && query.house() != House.NONE;
        empty.setText(total == 0 ? filtered ? tr("no_se_han_encontrado_miembros_que_coincidan")
                : tr("el_anuario_aun_no_tiene_miembros") : tr("esta_pagina_no_contiene_miembros_de_la"));
        table.getItems().setAll(result.items());
        table.scrollTo(0);
        if (total == 0) {
            resultCount.setText(tr("0_resultados"));
        } else {
            int offset = pageIndex * query.size();
            int expected = Math.min(query.size(), total - offset);
            resultCount.setText(result.items().size() == expected
                    ? tr("d_d_de_d_s").formatted(offset + 1, offset + expected, total,
                            total == 1 ? tr("resultado") : tr("resultados"))
                    : tr("d_miembros_visibles_en_esta_pagina_d")
                            .formatted(result.items().size(), total));
        }
        updatePages(totalPages);
        restoreListing();
        setPagingDisabled(false);
        return true;
    }

    private void updatePages(int totalPages) {
        updatingPages = true;
        pages = totalPages;
        page.getItems().setAll(IntStream.rangeClosed(1, pages).boxed().toList());
        page.setValue(pages > 0 ? pageIndex + 1 : null);
        pageCount.setText(tr("de_2") + pages);
        updatingPages = false;
    }

    private void setPagingDisabled(boolean loading) {
        previous.setDisable(loading || pageIndex == 0);
        next.setDisable(loading || pageIndex + 1 >= pages);
        page.setDisable(loading || pages < 2);
    }

    @FXML
    private void createCharacter() {
        openForm(null, false);
    }

    private void openForm(CharacterProfile profile, boolean fromDetail) {
        if (activeForm != null) return;
        Node previous = fromDetail ? detail : listing;
        String previousTitle = sectionTitle.get();
        Runnable close = () -> {
            activeForm.dispose();
            students.getChildren().remove(activeForm);
            activeForm = null;
            setShown(previous, true);
            if (pendingRefresh) Platform.runLater(this::updateYearbook);
            sectionTitle.set(previousTitle);
            if (!fromDetail) table.requestFocus();
            else {
                Node editAction = detail.lookup("#edit");
                if (editAction != null && !editAction.isDisabled()) editAction.requestFocus();
            }
        };
        var form = new StudentForm(profile, demoNotice.isVisible(),
                (editor, value) -> (profile == null ? repository.save(value) : repository.update(editor.original(), value))
                .whenComplete((saved, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        editor.showSaveFailure(failure);
                        return;
                    }
                    close.run();
                    String notice = profile == null ? tr("se_anadio_a") + saved.nombre() + "."
                            : tr("se_guardaron_los_cambios_de") + saved.nombre() + ".";
                    loadPage(notice);
                    if (fromDetail) {
                        detailController.showProfile(saved);
                        sectionTitle.set(tr("ficha") + saved.nombre());
                        detailController.showNotice(notice);
                    } else if (profile == null && !demoNotice.isVisible() && students.isVisible() && !mediaPicker) {
                        showDetail(saved);
                        detailController.showNotice(notice);
                    }
                })), repository::findById, () -> {
                    boolean checkListing = activeForm.uncertainCreate();
                    close.run();
                    if (checkListing) {
                        resetPage();
                    }
                });
        activeForm = form;
        setShown(previous, false);
        sectionTitle.set(profile == null ? tr("nuevo_miembro") : tr("editar_miembro"));
        students.getChildren().add(form);
        form.focusName();
    }

    private void editFromList(CharacterProfile member) {
        if (readingMemberForEdit || deletingMember) return;
        if (demoNotice.isVisible()) {
            openForm(member, false);
            return;
        }
        long sequence = detailRequest;
        readingMemberForEdit = true;
        if (!listingContent.isVisible()) listingStatusController.showLoading(tr("reconectando"));
        repository.findById(member.id()).whenComplete((current, failure) -> Platform.runLater(() -> {
            readingMemberForEdit = false;
            // Evita que una consulta anterior reemplace la ficha que se acaba de abrir.
            if (sequence != detailRequest) return;
            restoreListing();
            if (!listing.isVisible()) return;
            if (failure != null || current.isEmpty()) {
                var issue = ApiFailure.serviceIssue(failure);
                if (issue.isPresent()) {
                    showListingUnavailable(issue.orElseThrow(), () -> editFromList(member));
                    return;
                }
                actionNotice.setText(failure != null ? apiError(failure) : tr("el_miembro_ya_no_esta_disponible"));
                actionNotice.setVisible(true);
                return;
            }
            openForm(current.orElseThrow(), false);
        }));
    }

    private void deleteFromDetail(CharacterProfile member) {
        if (!demoNotice.isVisible()) {
            confirmDelete(member, true);
            return;
        }
        // La pestaña Magia puede haber actualizado el documento desde que se abrió la ficha.
        detail.setDisable(true);
        repository.findById(member.id()).whenComplete((current, failure) -> Platform.runLater(() -> {
            detail.setDisable(false);
            if (failure != null || current.isEmpty()) {
                detailController.showDeleteFailure(tr("no_se_pudo_consultar_la_ficha_vigente_2"));
                return;
            }
            confirmDelete(current.orElseThrow(), true);
        }));
    }

    private void confirmDelete(CharacterProfile member, boolean fromDetail) {
        if (deletingMember || readingMemberForEdit) return;
        Node origin = fromDetail ? detail : listing;
        ConfirmationDialog.ask(origin, new ConfirmationDialog.Spec(tr("eliminar_miembro"),
                tr("la_ficha_se_dara_de_baja_junto"),
                "delete", member, List.of(), ConfirmationDialog.Kind.DESTRUCTIVE, tr("eliminar_miembro")), () -> {
            long sequence = detailRequest;
            deletingMember = true;
            repository.delete(member).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                deletingMember = false;
                if (failure == null) {
                    if (fromDetail && sequence == detailRequest && detail.isVisible()) {
                        closeDetail();
                    }
                    loadPage(tr("se_dio_de_baja_a") + member.nombre() + ".");
                } else {
                    String message = demoNotice.isVisible()
                            ? tr("no_se_pudo_dar_de_baja_al")
                            : apiError(failure);
                    if (fromDetail && sequence == detailRequest && detail.isVisible()) {
                        detailController.showDeleteFailure(message);
                    } else loadPage(message);
                }
            }));
        });
    }

    private void openDetail(UUID id) {
        long sequence = ++detailRequest;
        sectionTitle.set(tr("ficha_individual"));
        setShown(listing, false);
        setShown(detail, true);
        detailController.showLoading();
        repository.loadDetail(id).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (sequence != detailRequest) {
                return;
            }
            if (failure != null || result.isEmpty()) {
                detailController.showLoadError(failure, () -> {
                    if (sequence == detailRequest) openDetail(id);
                });
            } else {
                showDetail(result.orElseThrow());
            }
        }));
    }

    private void showDetail(CharacterProfile profile) {
        setShown(listing, false);
        setShown(detail, true);
        detailController.showProfile(profile);
        if (mediaPicker) detailController.selectMediaTab();
        sectionTitle.set(tr("ficha") + profile.nombre());
    }

    private void closeDetail() {
        detailRequest++;
        detailController.clearProfile();
        sectionTitle.set(listingTitle());
        setShown(detail, false);
        setShown(listing, true);
        photos.clear();
        table.refresh();
        table.requestFocus();
    }

    boolean blocksClose() { return activeForm != null && activeForm.blocksClose() || detailController.blocksClose(); }

    boolean hasForm() { return activeForm != null; }

    void leaveForm(Runnable action) { activeForm.leaveAndClose(action); }

    void leaveMagic(Runnable action) {
        if (activeForm == null) detailController.leaveMagic(action);
        else activeForm.leave(action);
    }

    private final class NameCell extends TableCell<CharacterProfile, CharacterProfile> {
        private final TableWordLines fullName = new TableWordLines("students-name");
        private final Tooltip tooltip = new Tooltip();
        private final StudentPortrait portrait = new StudentPortrait("table-portrait");
        private final HBox content = new HBox(portrait, fullName);

        private NameCell() {
            content.getStyleClass().add("table-name-content");
            fullName.prefWidthProperty().bind(Bindings.max(0, widthProperty().subtract(
                    Bindings.createDoubleBinding(() -> portrait.prefWidth(-1) + content.getSpacing()
                            + getInsets().getLeft() + getInsets().getRight(),
                            portrait.prefWidthProperty(), content.spacingProperty(), insetsProperty()))));
            content.setMouseTransparent(true);
            content.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(CharacterProfile item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(empty || item == null ? null : content);
            if (empty || item == null) {
                portrait.clear();
                setAccessibleText(null);
                setTooltip(null);
                return;
            }
            fullName.setText(item.nombre());
            tooltip.setText(item.nombre());
            setTooltip(tooltip);
            setAccessibleText(item.nombre());
            portrait.show(item, photos.computeIfAbsent(item.fotografia(), key -> StudentPortrait.image(key, 96, demoNotice.isVisible())));
        }
    }

    private final class MemberColumnLayout extends ConstrainedColumnResizeBase
            implements javafx.util.Callback<TableView.ResizeFeatures, Boolean> {
        private final javafx.beans.binding.DoubleExpression density = ResponsiveLayout.scale(table);

        @Override
        public Boolean call(TableView.ResizeFeatures fit) {
            double width = fit.getContentWidth();
            if (width <= 0 || fit.getColumn() != null) return false;
            double scale = density.get();
            double action = Math.ceil(ACTION_COLUMN_WIDTH * scale);
            double home = Math.ceil(100 * scale);
            double role = Math.ceil(103 * scale);
            double kind = Math.ceil(105 * scale);
            double surplus = Math.max(0, width - action - home - role - kind - 138 * scale);
            home += Math.floor(surplus * 0.06);
            role += Math.floor(surplus * 0.06);
            kind += Math.floor(surplus * 0.18);
            // Si falta espacio, primero se reducen las columnas de nombre y especie.
            kind = Math.min(kind, Math.max(0, (width - action - home - role) * 0.48));
            fit.setColumnWidth(actions, action);
            fit.setColumnWidth(house, home);
            fit.setColumnWidth(roleColumn, role);
            fit.setColumnWidth(species, kind);
            fit.setColumnWidth(name, Math.max(0, width - action - home - role - kind));
            return true;
        }
    }

    private static final class TableWordLines extends VBox {
        private final Label first = new Label();
        private final Label second = new Label();
        private final Text measure = new Text();
        private String text = "";

        TableWordLines(String cssClass) {
            getStyleClass().add("table-word-lines");
            setMinWidth(0);
            setMouseTransparent(true);
            for (var label : List.of(first, second)) {
                label.getStyleClass().add(cssClass);
                label.setMinWidth(0);
                label.setMaxWidth(Double.MAX_VALUE);
                label.setTextOverrun(OverrunStyle.WORD_ELLIPSIS);
            }
            second.managedProperty().bind(second.visibleProperty());
            getChildren().addAll(first, second);
            prefWidthProperty().addListener((property, before, after) -> updateLines());
            first.fontProperty().addListener((property, before, after) -> updateLines());
        }

        void setText(String value) {
            text = value == null ? "" : value.strip().replaceAll("(?U)\\s+", " ");
            updateLines();
        }

        private void updateLines() {
            measure.setFont(first.getFont());
            measure.setText(text);
            double width = getPrefWidth();
            int space = text.length();
            while (space > 0 && measure.getLayoutBounds().getWidth() > width) {
                space = text.lastIndexOf(' ', space - 1);
                if (space > 0) measure.setText(text.substring(0, space));
            }
            boolean split = space > 0 && space < text.length();
            first.setText(split ? text.substring(0, space) : text);
            second.setText(split ? text.substring(space + 1) : "");
            second.setVisible(split);
        }
    }

    private final class ActionCell extends TableCell<CharacterProfile, CharacterProfile> {
        private final HBox buttons = new HBox();

        private ActionCell() {
            buttons.setAlignment(Pos.CENTER_LEFT);
            buttons.getStyleClass().add("table-action-content");
            for (var action : new CharacterAction[]{CharacterAction.VIEW, CharacterAction.EDIT, CharacterAction.DELETE}) {
                var button = new Button("", Icons.create(action.icon, "students-action-icon"));
                button.getStyleClass().addAll("students-action", "member-" + action.icon);
                button.setTooltip(new Tooltip(action.label));
                button.setAccessibleText(action.label);
                button.setOnAction(event -> {
                    var item = getItem();
                    if (item != null) {
                        if (action == CharacterAction.VIEW) {
                            openDetail(item.id());
                        } else if (action == CharacterAction.EDIT) {
                            table.getSelectionModel().select(item);
                            editFromList(item);
                        } else {
                            table.getSelectionModel().select(item);
                            confirmDelete(item, false);
                        }
                    }
                });
                buttons.getChildren().add(button);
            }
        }

        @Override
        protected void updateItem(CharacterProfile item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(empty || item == null ? null : buttons);
            for (Node button : buttons.getChildren()) {
                button.setAccessibleHelp(empty || item == null ? null : tr("miembro_2") + item.nombre());
            }
        }
    }

    enum CharacterAction {
        VIEW(tr("consultar_ficha"), "view"),
        EDIT(tr("editar_miembro"), "edit"), DELETE(tr("eliminar_miembro"), "delete");

        final String label;
        private final String icon;

        CharacterAction(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }
}
