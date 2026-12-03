package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterProfile.House;
import es.legadoescamado.anuario.characters.CharacterRepository;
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

public final class StudentsController {
    private static final double ACTION_COLUMN_WIDTH = 96;
    private static final SpeciesCatalog.Entry ALL_SPECIES =
            new SpeciesCatalog.Entry("all", "Todas las especies", null, List.of());
    private static final String CUSTOM_SPECIES_HINT = "Introduce una denominación exacta y pulsa Aplicar. Mientras tanto se mantiene el filtro anterior.";
    private final PauseTransition searchDelay = new PauseTransition(Duration.millis(220));
    private final ToggleGroup filters = new ToggleGroup();
    private final Map<String, Image> photos = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) { return size() > 64; }
    };

    @FXML private TextField search;
    @FXML private StackPane searchBox;
    @FXML private FlowPane houses;
    @FXML private Label demoNotice, empty, resultCount, pageCount, actionNotice;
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
    private long detailRequest;
    private boolean updatingPages;
    private boolean updatingFilters;
    private SpeciesComboBox speciesFilter;
    private String speciesValue;
    private SpeciesMatch speciesMatch = SpeciesMatch.EXACT;
    private boolean readingMemberForEdit;
    private boolean deletingMember;
    private StudentForm activeForm;
    private final ReadOnlyStringWrapper sectionTitle = new ReadOnlyStringWrapper("Comunidad educativa");

    ReadOnlyStringProperty sectionTitleProperty() {
        return sectionTitle.getReadOnlyProperty();
    }

    @FXML
    private void initialize() {
        setShown(detail, false);
        var searchIcon = Icons.create("search", "students-search-icon");
        StackPane.setAlignment(searchIcon, Pos.CENTER_LEFT);
        searchBox.getChildren().add(searchIcon);
        var all = addHouseFilter("Todas", null);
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
        speciesFilter.setAccessibleText("Filtrar por especie");
        speciesFilter.choose(ALL_SPECIES);
        speciesFilter.choiceProperty().addListener((property, before, selected) -> changeSpecies(selected));
        houses.getChildren().add(speciesFilter);
        customSpeciesFilter.textProperty().addListener((property, before, text) ->
                speciesFilterMessage.setText(CUSTOM_SPECIES_HINT));
        all.setSelected(true);
        roleFilter.getItems().add("Todos los roles");
        for (Role role : Role.values()) roleFilter.getItems().add(role.toString());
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
            showLoading();
            searchDelay.playFromStart();
        });
        retry.managedProperty().bind(retry.visibleProperty());
        demoNotice.managedProperty().bind(demoNotice.visibleProperty());
        actionNotice.managedProperty().bind(actionNotice.visibleProperty());
        configureColumns();
    }

    void open(CharacterRepository source, boolean demo) {
        repository = source;
        if (!demo) {
            // FastAPI defines the ordering of its paginated results.
            for (var column : List.of(name, house, species, roleColumn)) column.setSortable(false);
            table.getSortOrder().clear();
        }
        demoNotice.setVisible(demo);
        String filterHelp = demo ? "Filtra por las categorías del catálogo o por una denominación exacta con «Otra»."
                : "FastAPI busca la denominación exacta del catálogo. Usa «Otra» para variantes. «No especificada» no está disponible en modo API.";
        speciesFilter.setAccessibleHelp(filterHelp);
        speciesFilter.setTooltip(new Tooltip(filterHelp));
        detailController.configure(demo, this::closeDetail, student -> openForm(student, true), this::deleteFromDetail);
        loadPage();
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
        return "No se pudo completar la consulta a FastAPI.";
    }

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
        name.setUserData(Field.NAME);
        house.setUserData(Field.HOUSE);
        species.setUserData(Field.SPECIES);
        roleColumn.setUserData(Field.ROLE);
        name.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue()));
        actions.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue()));
        house.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue().house()));
        species.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(SpeciesCatalog.label(row.getValue().especie())));
        roleColumn.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue().rol()));
        species.setCellFactory(column -> wrappingCell("species-value"));
        roleColumn.setCellFactory(column -> wrappingCell("role-value"));
        configureMemberColumns();
    }

    private TableCell<CharacterProfile, String> wrappingCell(String styleClass) {
        return new TableCell<>() {
            private final Text value = new Text();

            {
                value.getStyleClass().add(styleClass);
                value.setMouseTransparent(true);
                value.wrappingWidthProperty().bind(Bindings.max(1, widthProperty().subtract(
                        Bindings.createDoubleBinding(() -> getInsets().getLeft() + getInsets().getRight(),
                                insetsProperty()))));
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                value.setText(empty ? null : item);
                setAccessibleText(empty ? null : item);
                setGraphic(empty ? null : value);
            }
        };
    }

    private void configureMemberColumns() {
        name.setCellFactory(column -> new NameCell());
        actions.setCellFactory(column -> new ActionCell());
        house.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();
            { badge.setMouseTransparent(true); }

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
        var actionWidth = ResponsiveLayout.scale(table).multiply(ACTION_COLUMN_WIDTH);
        actions.minWidthProperty().bind(actionWidth);
        actions.maxWidthProperty().bind(actionWidth);
        var extraWidth = Bindings.max(0, table.widthProperty().subtract(ResponsiveLayout.TABLE_COLUMNS_GROWTH_WIDTH));
        house.minWidthProperty().bind(extraWidth.multiply(0.17).add(89));
        species.minWidthProperty().bind(extraWidth.multiply(0.16).add(61));
        roleColumn.minWidthProperty().bind(extraWidth.multiply(0.14).add(75));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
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
                // Let TableView finish its sort before clearing the current selection.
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
            speciesFilterMessage.setText("Especie aplicada · " + value);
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
        showLoading();
        var order = table.getSortOrder().stream()
                .map(column -> new CharacterRepository.Sort((Field) column.getUserData(),
                        column.getSortType() == TableColumn.SortType.ASCENDING))
                .toList();
        var query = new CharacterRepository.Query(search.getText(),
                (House) filters.getSelectedToggle().getUserData(), Role.fromLabel(roleFilter.getValue()),
                pageIndex, pageSize.getValue(), order, speciesValue, speciesMatch);
        repository.search(query).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (sequence != request) {
                return;
            }
            if (failure == null) {
                if (!showPage(result, query)) {
                    loadPage(notice);
                    return;
                }
            } else {
                var cause = ApiFailure.cause(failure);
                boolean pending = cause instanceof UnsupportedOperationException;
                resultCount.setText("Listado no disponible");
                var issue = ApiFailure.serviceIssue(cause);
                if (!demoNotice.isVisible() && issue.isPresent()) {
                    showListingUnavailable(issue.orElseThrow(), () -> {
                        if (sequence == request) loadPage(notice);
                    });
                    return;
                }
                restoreListing();
                empty.setText(pending ? "El listado de FastAPI aún no está disponible."
                        : demoNotice.isVisible() ? "No se pudo cargar el listado de demostración."
                        : apiError(failure));
                if (table.getItems().isEmpty()) updatePages(0);
                else resultCount.setText("Listado no actualizado · Datos anteriores");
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
        empty.setText("Cargando miembros…");
        resultCount.setText(table.getItems().isEmpty() ? "Cargando…" : "Actualizando… · Datos anteriores");
        if (!listingContent.isVisible()) listingStatusController.showLoading("Reconectando…");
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
        empty.setText(total == 0 ? filtered ? "No se han encontrado miembros que coincidan con los filtros seleccionados"
                : "El anuario aún no tiene miembros." : "Esta página no contiene miembros de la comunidad educativa.");
        table.getItems().setAll(result.items());
        table.scrollTo(0);
        if (total == 0) {
            resultCount.setText("0 resultados");
        } else {
            int offset = pageIndex * query.size();
            int expected = Math.min(query.size(), total - offset);
            resultCount.setText(result.items().size() == expected
                    ? "%d–%d de %d %s".formatted(offset + 1, offset + expected, total,
                            total == 1 ? "resultado" : "resultados")
                    : "%d miembros visibles en esta página · %d resultados de FastAPI"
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
        pageCount.setText("de " + pages);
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
            sectionTitle.set(previousTitle);
            if (!fromDetail) table.requestFocus();
        };
        var form = new StudentForm(profile, demoNotice.isVisible(),
                (editor, value) -> (profile == null ? repository.save(value) : repository.update(editor.original(), value))
                .whenComplete((saved, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        editor.showSaveFailure(failure);
                        return;
                    }
                    close.run();
                    String notice = profile == null ? "Se añadió a " + saved.nombre() + "."
                            : "Se guardaron los cambios de " + saved.nombre() + ".";
                    loadPage(notice);
                    if (fromDetail) {
                        detailController.showProfile(saved);
                        sectionTitle.set("Ficha — " + saved.nombre());
                        detailController.showNotice(notice);
                    } else if (profile == null && !demoNotice.isVisible() && students.isVisible()) {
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
        sectionTitle.set(profile == null ? "Nuevo miembro" : "Editar miembro");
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
        if (!listingContent.isVisible()) listingStatusController.showLoading("Reconectando…");
        repository.findById(member.id()).whenComplete((current, failure) -> Platform.runLater(() -> {
            readingMemberForEdit = false;
            if (sequence != detailRequest) return;
            restoreListing();
            if (!listing.isVisible()) return;
            if (failure != null || current.isEmpty()) {
                var issue = ApiFailure.serviceIssue(failure);
                if (issue.isPresent()) {
                    showListingUnavailable(issue.orElseThrow(), () -> editFromList(member));
                    return;
                }
                actionNotice.setText(failure != null ? apiError(failure) : "El miembro ya no está disponible.");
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
        // The Magia tab may have updated the document since the personal ficha was opened.
        detail.setDisable(true);
        repository.findById(member.id()).whenComplete((current, failure) -> Platform.runLater(() -> {
            detail.setDisable(false);
            if (failure != null || current.isEmpty()) {
                detailController.showDeleteFailure("No se pudo consultar la ficha vigente para dar de baja al miembro.");
                return;
            }
            confirmDelete(current.orElseThrow(), true);
        }));
    }

    private void confirmDelete(CharacterProfile member, boolean fromDetail) {
        if (deletingMember || readingMemberForEdit) return;
        Node origin = fromDetail ? detail : listing;
        ConfirmationDialog.ask(origin, new ConfirmationDialog.Spec("Eliminar miembro",
                "La ficha se dará de baja junto con sus alias y nacionalidades y dejará de aparecer en el listado.",
                "delete", member, List.of(), ConfirmationDialog.Kind.DESTRUCTIVE, "Eliminar miembro"), () -> {
            long sequence = detailRequest;
            deletingMember = true;
            repository.delete(member).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                deletingMember = false;
                if (failure == null) {
                    if (fromDetail && sequence == detailRequest && detail.isVisible()) {
                        closeDetail();
                    }
                    loadPage("Se dio de baja a " + member.nombre() + ".");
                } else {
                    String message = demoNotice.isVisible()
                            ? "No se pudo dar de baja al miembro. Comprueba que la ficha sigue disponible e inténtalo de nuevo."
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
        sectionTitle.set("Ficha individual");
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
        sectionTitle.set("Ficha — " + profile.nombre());
    }

    private void closeDetail() {
        detailRequest++;
        detailController.clearProfile();
        sectionTitle.set("Comunidad educativa");
        setShown(detail, false);
        setShown(listing, true);
        table.requestFocus();
    }

    boolean blocksClose() { return activeForm != null && activeForm.blocksClose(); }

    boolean hasForm() { return activeForm != null; }

    void leaveForm(Runnable action) { activeForm.leaveAndClose(action); }

    private final class NameCell extends TableCell<CharacterProfile, CharacterProfile> {
        private final Text fullName = new Text();
        private final StudentPortrait portrait = new StudentPortrait("table-portrait");
        private final HBox content = new HBox(portrait, fullName);

        private NameCell() {
            fullName.getStyleClass().add("students-name");
            content.getStyleClass().add("table-name-content");
            fullName.wrappingWidthProperty().bind(Bindings.max(1, widthProperty().subtract(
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
                setAccessibleText(null);
                return;
            }
            fullName.setText(item.nombre());
            setAccessibleText(item.nombre());
            portrait.show(item, photos.computeIfAbsent(item.fotografia(), key -> StudentPortrait.image(key, 96, demoNotice.isVisible())));
        }
    }

    private final class ActionCell extends TableCell<CharacterProfile, CharacterProfile> {
        private final HBox buttons = new HBox();

        private ActionCell() {
            buttons.setAlignment(Pos.CENTER_LEFT);
            buttons.getStyleClass().add("table-action-content");
            for (var action : new CharacterAction[]{CharacterAction.VIEW, CharacterAction.EDIT, CharacterAction.DELETE}) {
                var button = new Button("", Icons.create(action.icon, "students-action-icon"));
                button.getStyleClass().add("students-action");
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
        }
    }

    enum CharacterAction {
        VIEW("Consultar ficha", "view"),
        EDIT("Editar miembro", "edit"), DELETE("Eliminar miembro", "delete");

        final String label;
        private final String icon;

        CharacterAction(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }
}
