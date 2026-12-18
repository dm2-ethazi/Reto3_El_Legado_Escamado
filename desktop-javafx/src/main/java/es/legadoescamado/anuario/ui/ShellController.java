package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.AppLog;

import es.legadoescamado.anuario.config.Texts;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiClient;
import es.legadoescamado.anuario.api.Transfers;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MockCharacterRepository;
import es.legadoescamado.anuario.characters.HttpCharacterRepository;
import es.legadoescamado.anuario.config.ApiConfiguration;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.util.EnumMap;
import java.util.Map;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Coordina la navegación principal, las preferencias de conexión y la sincronización del anuario. */
public final class ShellController {
    private static final PseudoClass ONLINE = PseudoClass.getPseudoClass("online");
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");
    private static final PseudoClass WARNING = PseudoClass.getPseudoClass("warning");
    private static final PseudoClass CHECKING = PseudoClass.getPseudoClass("checking");
    private static final PseudoClass KEYBOARD_FOCUS = PseudoClass.getPseudoClass("keyboard-focus");
    private static final Section[] SHORTCUTS = {Section.STUDENTS, Section.MEDIA, Section.REPORTS, Section.SYNC};

    @FXML private BorderPane shell;
    @FXML private VBox sidebar;
    @FXML private StackPane brandMark;
    @FXML private ImageView brandLogo;
    @FXML private VBox menu, secondaryMenu;
    @FXML private Label connectionStatus;
    @FXML private Label connectionDetail;
    @FXML private Label connectionSecondary;
    @FXML private Button refreshConnection;
    @FXML private Button keyboardHelp;
    @FXML private ScrollPane viewport;
    @FXML private StackPane mainArea;
    @FXML private ImageView mainBackground;
    @FXML private VBox dashboard;
    @FXML private StackPane hero;
    @FXML private GridPane shortcuts;

    private final ApiClient apiClient = new ApiClient();
    private final Map<Section, ToggleButton> navigation = new EnumMap<>(Section.class);
    private final Timeline monitor = new Timeline(new KeyFrame(Duration.seconds(30), event -> checkConnection()));
    private String baseUrl = ApiConfiguration.configuredUrl();
    private long requestSequence;
    private long previewSequence;
    private boolean checking;
    private boolean keyboardInput;
    private boolean readingSettings;
    private boolean saving;
    private VBox settings;
    private VBox sync;
    @FXML private javafx.scene.control.ComboBox<Texts.Language> language;
    @FXML private Label languageLabel;
    private final LanguagePreference preference = new LanguagePreference(this::refreshLanguage);
    private SettingsView settingsView = new SettingsView(preference);
    private Label settingsResult;
    private Label settingsFeedback;
    private Button testConnection;
    private TextField apiUrl;
    private ApiClient.HealthCheck lastHealth;
    private java.time.Instant lastChecked;
    private Section activeSection;
    private Node studentsView;
    private StudentsController studentsController;
    private Node reportsView;
    private ReportsController reportsController;
    private final boolean demo = Boolean.getBoolean("anuario.students.demo");
    private final ReadOnlyStringWrapper windowTitle = new ReadOnlyStringWrapper();

    public ReadOnlyStringProperty windowTitleProperty() {
        return windowTitle.getReadOnlyProperty();
    }

    @FXML
    private void initialize() {
        ResponsiveLayout.bindShell(shell, sidebar, mainArea);
        ResponsiveLayout.coverTopRight(mainArea, mainBackground);
        keyboardHelp.setGraphic(Icons.create("keyboard", "nav-icon"));
        keyboardHelp.setTooltip(new Tooltip(tr("atajos_de_teclado_f1")));
        keyboardHelp.setOnAction(event -> KeyboardNavigation.showHelp(keyboardHelp));
        shell.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            keyboardInput = true;
            navigation.values().forEach(item ->
                    item.pseudoClassStateChanged(KEYBOARD_FOCUS, item.isFocused()));
        });
        shell.addEventFilter(MouseEvent.ANY, event -> {
            keyboardInput = false;
            navigation.values().forEach(item -> item.pseudoClassStateChanged(KEYBOARD_FOCUS, false));
        });
        secondaryMenu.disableProperty().bind(menu.disableProperty());
        ToggleGroup group = new ToggleGroup();
        for (Section section : Section.values()) {
            ToggleButton item = new ToggleButton(section.title(), Icons.create(section.icon, "nav-icon"));
            item.setId(section.icon + "-nav");
            item.getStyleClass().add("nav-item");
            item.focusedProperty().addListener((observable, wasFocused, focused) ->
                    item.pseudoClassStateChanged(KEYBOARD_FOCUS, focused && keyboardInput));
            item.setToggleGroup(group);
            item.setMaxWidth(Double.MAX_VALUE);
            item.setWrapText(true);
            item.setOnAction(event -> navigate(section));
            item.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER) {
                    item.fire();
                    event.consume();
                } else if (event.getCode() == KeyCode.TAB && !event.isControlDown() && !event.isAltDown()
                        && !event.isMetaDown()) {
                    int next = section.ordinal() + (event.isShiftDown() ? -1 : 1);
                    var sections = Section.values();
                    if (next >= 0 && next < sections.length) {
                        navigation.get(sections[next]).requestFocus();
                        event.consume();
                    }
                }
            });
            navigation.put(section, item);
            (section == Section.ABOUT ? secondaryMenu : menu).getChildren().add(item);
        }
        refreshConnection.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.TAB && event.isShiftDown() && !event.isControlDown()
                    && !event.isAltDown() && !event.isMetaDown()) {
                navigation.get(Section.ABOUT).requestFocus();
                event.consume();
            }
        });
        for (Section section : SHORTCUTS) {
            var title = new Label(section.title());
            title.getStyleClass().add("card-title");
            title.setWrapText(true);
            title.setTextAlignment(TextAlignment.CENTER);
            title.setAlignment(Pos.CENTER);
            title.setMaxWidth(Double.MAX_VALUE);
            title.setMinHeight(Region.USE_PREF_SIZE);
            var description = new Label(section.description());
            description.getStyleClass().add("card-description");
            description.setWrapText(true);
            description.setTextAlignment(TextAlignment.CENTER);
            description.setAlignment(Pos.TOP_CENTER);
            description.setMaxWidth(Double.MAX_VALUE);
            var icon = Icons.create(section.icon, "card-icon");
            var contents = new VBox(icon, title, description);
            contents.getStyleClass().add("card-content");
            contents.setAlignment(Pos.CENTER);
            contents.setMouseTransparent(true);

            Button card = new Button("", contents);
            contents.prefWidthProperty().bind(Bindings.max(0,
                    card.widthProperty().subtract(Bindings.createDoubleBinding(
                            () -> card.getInsets().getLeft() + card.getInsets().getRight(), card.insetsProperty()))));
            card.setId(section.icon + "-shortcut");
            card.setAccessibleText(section.title());
            card.setAccessibleHelp(section.description());
            card.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            card.getStyleClass().add("shortcut");
            card.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            card.setOnAction(event -> {
                navigate(section);
                navigation.get(section).requestFocus();
            });
            shortcuts.getChildren().add(card);
        }
        languageLabel.setGraphic(Icons.create("language", "service-icon"));
        languageLabel.setLabelFor(language);
        preference.connect(language);
        ResponsiveLayout.bindDashboard(mainArea, hero, shortcuts);
        navigate(Section.HOME);
        connectionDetail.setMinHeight(Region.USE_PREF_SIZE);
        bindBrandLogo();
    }

    private void refreshLanguage() {
        var host = (StackPane) shell.getParent();
        var section = activeSection;
        String draft = apiUrl == null ? null : apiUrl.getText();
        stopMedia();
        previewSequence++;
        probeId++;
        settings = sync = null;
        testConnection = null;
        settingsView = new SettingsView(preference);
        syncView = new SyncView();
        studentsView = reportsView = null;
        studentsController = null;
        reportsController = null;
        activeSection = null;
        var loader = new FXMLLoader(getClass().getResource("fxml/shell.fxml"), Texts.bundle());
        loader.setControllerFactory(type -> this);
        try {
            loader.load();
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        host.getChildren().setAll(shell);
        if (lastHealth != null) renderStatus(lastHealth);
        if (importing) {
            syncPage();
            syncView.spinner.setVisible(true);
            syncView.availability.setText(tr("importacion_en_curso_2"));
        }
        if (draft != null) {
            settingsPage();
            apiUrl.setText(draft);
        }
        showSection(section);
        if (host.getScene() != null && host.getScene().getWindow() instanceof Stage stage) {
            stage.setFullScreenExitHint(tr("exitFullScreen"));
        }
    }

    private void bindBrandLogo() {
        var crop = brandLogo.getViewport();
        double aspectRatio = crop.getWidth() / crop.getHeight();
        var preferredWidth = brandMark.widthProperty().multiply(0.74);
        brandMark.prefHeightProperty().bind(preferredWidth.divide(aspectRatio));
        // Mantiene visible el logotipo cuando queda poca altura para la navegación.
        brandMark.minHeightProperty().bind(Bindings.min(preferredWidth, 54).divide(aspectRatio));
        brandLogo.fitWidthProperty().bind(Bindings.max(1, Bindings.min(
                preferredWidth, brandMark.heightProperty().multiply(aspectRatio))));
        brandLogo.layoutXProperty().bind(brandMark.widthProperty().subtract(brandLogo.fitWidthProperty()).divide(2));
        brandLogo.layoutYProperty().bind(brandMark.heightProperty()
                .subtract(brandLogo.fitWidthProperty().divide(aspectRatio)).divide(2));
    }

    private void navigate(Section section) {
        if (saving && activeSection == Section.SETTINGS) {
            navigation.get(activeSection).setSelected(true);
            return;
        }
        if (section != activeSection && studentsController != null && studentsController.hasForm()) {
            navigation.get(activeSection).setSelected(true);
            studentsController.leaveForm(() -> showSection(section));
            return;
        }
        if (section != activeSection && studentsController != null && studentsController.blocksClose()) {
            navigation.get(activeSection).setSelected(true);
            studentsController.leaveMagic(() -> showSection(section));
            return;
        }
        showSection(section);
    }

    private void showSection(Section section) {
        showSection(section, false);
    }

    private void showSection(Section section, boolean fromMemberReport) {
        navigation.get(section).setSelected(true);
        if (activeSection == section) {
            return;
        }
        Section previousSection = activeSection;
        if (previousSection == Section.REPORTS) reportsController.deactivate();
        activeSection = section;
        windowTitle.set(tr("anuario_digital_2") + (section == Section.HOME ? tr("principal") : section.title()));
        Node content = switch (section) {
            case HOME -> dashboard;
            case STUDENTS, MEDIA -> studentsPage();
            case REPORTS -> reportsPage(fromMemberReport ? () -> navigate(previousSection) : null);
            case SETTINGS -> settingsPage();
            case ABOUT -> aboutPage();
            case SYNC -> syncPage();
        };
        boolean showingStudents = section == Section.STUDENTS || section == Section.MEDIA;
        boolean showingReports = section == Section.REPORTS;
        if (showingStudents) {
            studentsController.setMediaPicker(section == Section.MEDIA);
            windowTitle.set(tr("anuario_digital_2") + studentsController.sectionTitleProperty().get());
        }
        viewport.setVisible(!showingStudents && !showingReports);
        viewport.setManaged(!showingStudents && !showingReports);
        if (studentsView != null) {
            studentsView.setVisible(showingStudents);
            studentsView.setManaged(showingStudents);
        }
        if (reportsView != null) {
            reportsView.setVisible(showingReports);
            reportsView.setManaged(showingReports);
        }
        if (!showingStudents && !showingReports) {
            viewport.setContent(content);
            viewport.setFitToHeight(section == Section.HOME);
        }
        mainBackground.setVisible(section == Section.HOME);
        viewport.setVvalue(0);
    }

    public boolean confirmMagicBeforeClose(Runnable close) {
        if (studentsController == null || !studentsController.blocksClose()) return false;
        showSection(Section.STUDENTS);
        studentsController.leaveMagic(close);
        return true;
    }

    private Node studentsPage() {
        if (studentsView == null) {
            var loader = new FXMLLoader(getClass().getResource("fxml/students.fxml"), Texts.bundle());
            try {
                studentsView = loader.load();
                mainArea.getChildren().add(studentsView);
            } catch (IOException failure) {
                throw new IllegalStateException(tr("no_se_pudo_abrir_la_vista_de"), failure);
            }
            CharacterRepository repository = demo ? new MockCharacterRepository(java.nio.file.Path.of(
                    System.getProperty("anuario.students.store", "datos-locales/personajes.json")))
                    : new HttpCharacterRepository(apiClient, () -> baseUrl);
            studentsController = loader.getController();
            studentsController.sectionTitleProperty().addListener((property, previous, title) -> {
                if (activeSection == Section.STUDENTS || activeSection == Section.MEDIA) {
                    windowTitle.set(tr("anuario_digital_2") + title);
                }
            });
            studentsController.open(repository, demo, member -> {
                showSection(Section.REPORTS, true);
                reportsController.generateIndividual();
            });
        }
        return studentsView;
    }

    private Node reportsPage(Runnable returnToMember) {
        studentsPage();
        if (reportsView == null) {
            var loader = new FXMLLoader(getClass().getResource("fxml/reports.fxml"), Texts.bundle());
            try {
                reportsView = loader.load();
                mainArea.getChildren().add(reportsView);
            } catch (IOException failure) {
                throw new IllegalStateException(tr("no_se_pudo_abrir_la_vista_de_2"), failure);
            }
            reportsController = loader.getController();
        }
        reportsController.open(studentsController.repository(), studentsController.reportFilters(),
                studentsController.reportSelection(), demo, returnToMember);
        reportsController.configureCsv(demo ? null : transfers());
        return reportsView;
    }

    public boolean closeMediaViewer() {
        return studentsController != null && studentsController.closeMediaViewer();
    }

    public void installKeyboardNavigation(Stage stage) {
        new KeyboardNavigation(stage, this);
    }

    boolean openMemberSearch() { return openMemberAction("#search"); }

    boolean createFromHome() { return openMemberAction("#create"); }

    private boolean openMemberAction(String selector) {
        if (activeSection != Section.HOME) return false;
        navigate(Section.STUDENTS);
        return activeSection == Section.STUDENTS && KeyTips.activate(studentsView.lookup(selector));
    }

    boolean editSelectedMember() { return memberSection() && studentsController.editSelectedMember(); }

    boolean deleteSelectedMember() { return memberSection() && studentsController.deleteSelectedMember(); }

    boolean downloadFromViewer() { return memberSection() && studentsController.downloadFromViewer(); }

    boolean deleteViewerItem() { return memberSection() && studentsController.deleteViewerItem(); }

    boolean refreshActivePage() {
        return switch (activeSection) {
            case STUDENTS, MEDIA -> studentsController.refreshDisplayedData();
            case REPORTS -> KeyTips.activate(reportsView.lookup("#individual"))
                    || KeyTips.activate(reportsView.lookup("#listing"));
            case HOME, SYNC, SETTINGS -> {
                checkConnection();
                yield true;
            }
            case ABOUT -> false;
        };
    }

    private boolean memberSection() {
        return activeSection == Section.STUDENTS || activeSection == Section.MEDIA;
    }

    public void stopMedia() {
        if (studentsController != null) studentsController.stopMedia();
        if (reportsController != null) reportsController.deactivate();
    }

    private VBox settingsPage() {
        if (settings != null) return settings;
        var loader = new FXMLLoader(getClass().getResource("fxml/settings.fxml"), Texts.bundle());
        loader.setController(settingsView);
        try {
            settings = loader.load();
        } catch (IOException failure) {
            throw new IllegalStateException(tr("no_se_pudo_abrir_configuracion"), failure);
        }
        apiUrl = settingsView.apiUrl;
        apiUrl.setText(baseUrl);
        settingsResult = settingsView.apiSettingsResult;
        settingsFeedback = settingsView.feedback;
        testConnection = settingsView.testApiConnection;
        testConnection.setOnAction(event -> previewConnection());
        settingsView.saveApiSettings.setOnAction(event -> saveSettings(apiUrl.getText()));
        settingsView.restoreApiSettings.setOnAction(event -> saveSettings(ApiConfiguration.DEFAULT_URL));
        settings.setDisable(readingSettings);
        apiUrl.textProperty().addListener((property, previous, current) -> {
            AccessibilitySupport.error(apiUrl, null);
            previewSequence++;
            testConnection.setDisable(false);
            showSettingsResult(lastHealth, lastChecked, baseUrl);
        });
        showSettingsResult(lastHealth, lastChecked, baseUrl);
        return settings;
    }

    private void previewConnection() {
        ApiConfiguration configuration = parseDraft(apiUrl.getText());
        if (configuration == null) return;
        settingsFeedback.setText("");
        if (matchesActiveUrl(configuration)) {
            checkConnection();
            return;
        }
        long sequence = ++previewSequence;
        testConnection.setDisable(true);
        settingsView.checking(baseUrl, configuration.baseUrl().toString());
        apiClient.checkHealth(configuration).thenAccept(status -> Platform.runLater(() -> {
            if (sequence != previewSequence) return;
            testConnection.setDisable(false);
            showSettingsResult(status, java.time.Instant.now(), configuration.baseUrl().toString());
        }));
    }

    private ApiConfiguration parseDraft(String value) {
        try {
            return ApiConfiguration.parse(value);
        } catch (IllegalArgumentException exception) {
            settingsFeedback.setText(exception.getMessage());
            AccessibilitySupport.error(apiUrl, exception.getMessage());
            apiUrl.requestFocus();
            return null;
        }
    }

    private void saveSettings(String value) {
        ApiConfiguration configuration = parseDraft(value);
        if (configuration == null || saving) return;
        ConfirmationDialog.ask(apiUrl, new ConfirmationDialog.Spec(tr("guardar_configuracion"),
                tr("la_aplicacion_usara_esta_direccion_en_los"), "settings", null,
                java.util.List.of(configuration.baseUrl().toString()),
                ConfirmationDialog.Kind.WARNING, tr("confirmar_cambio")), () -> {
            saving = true;
            menu.setDisable(true);
            settings.setDisable(true);
            CompletableFuture.runAsync(() -> {
                try {
                    configuration.save(ApiConfiguration.settingsFile());
                } catch (IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
            }).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                saving = false;
                menu.setDisable(false);
                settings.setDisable(false);
                if (failure != null) {
                    settingsFeedback.setText(tr("no_se_pudo_guardar_la_configuracion"));
                    return;
                }
                if (sync != null && !matchesActiveUrl(configuration)) {
                    probeId++;
                    syncView.clearBatch();
                }
                baseUrl = configuration.baseUrl().toString();
                if (studentsController != null) studentsController.refreshApiSource();
                lastHealth = null;
                lastChecked = null;
                apiUrl.setText(baseUrl);
                previewSequence++;
                checking = false;
                settingsFeedback.setText(tr("configuracion_guardada"));
                checkConnection();
            }));
        });
    }
    private VBox syncPage() {
        if (sync != null) {
            probe();
            return sync;
        }
        var loader = new FXMLLoader(getClass().getResource("fxml/sync.fxml"), Texts.bundle());
        loader.setController(syncView);
        try {
            sync = loader.load();
        } catch (IOException failure) {
            throw new IllegalStateException(tr("no_se_pudo_abrir_sincronizacion"), failure);
        }
        syncView.configure(connectionStatus, connectionDetail, demo);
        syncView.updateYearbook.setOnAction(event -> reloadYearbook());
        syncView.importPotter.setOnAction(event -> confirmImport());
        probe();
        return sync;
    }

    private SyncView syncView = new SyncView();
    private boolean importing;
    private long probeId;

    private Transfers transfers() {
        return apiClient.transfers(ApiConfiguration.parse(baseUrl).baseUrl());
    }

    private void probe() {
        long id = ++probeId;
        syncView.importPotter.setDisable(true);
        if (demo || importing) return;
        syncView.availability.setText(tr("comprobando_compatibilidad"));
        try { ApiConfiguration.parse(baseUrl); }
        catch (IllegalArgumentException invalid) {
            syncView.availability.setText(tr("revisa_la_direccion_de_fastapi_en_configuracion"));
            return;
        }
        transfers().routes().whenComplete((routes, error) -> Platform.runLater(() -> {
            if (id != probeId || importing) return;
            boolean enabled = error == null && routes.post();
            syncView.importPotter.setDisable(!enabled);
            syncView.availability.setText(enabled ? tr("servicio_de_importacion_disponible")
                    : tr("importacion_no_disponible_comprueba_la_conexion_y"));
        }));
    }

    private void reloadYearbook() {
        if (studentsController == null) {
            studentsPage();
            studentsView.setManaged(false);
            studentsView.setVisible(false);
        } else studentsController.updateYearbook();
        if (activeSection == Section.REPORTS) reportsController.reloadMembers();
        checkConnection();
    }

    private void confirmImport() {
        if (demo || importing || syncView.importPotter.isDisabled()) return;
        var source = transfers();
        ConfirmationDialog.ask(syncView.importPotter, new ConfirmationDialog.Spec(tr("sincronizar_con_potterdb"),
                tr("fastapi_consultara_potterdb_para_incorporar_personajes_y")
                + tr("conservara_los_cambios_locales_segun_las_reglas"),
                "sync", null, java.util.List.of(), ConfirmationDialog.Kind.WARNING, tr("sincronizar")),
                () -> startImport(source));
    }

    private void startImport(Transfers source) {
        if (importing || demo || !source.base().equals(transfers().base())) return;
        importing = true;
        syncView.importPotter.setDisable(true);
        syncView.spinner.setVisible(true);
        syncView.availability.setText(tr("importacion_en_curso_2"));
        syncView.clearBatch();
        source.start().whenComplete((batch, error) -> Platform.runLater(() -> {
            importing = false;
            syncView.spinner.setVisible(false);
            probe();
            if (!source.base().equals(transfers().base())) return;
            if (error != null) {
                var cause = es.legadoescamado.anuario.api.ApiFailure.cause(error);
                syncView.outcome.setText(cause instanceof Transfers.ImportError ? cause.getMessage()
                        : tr("resultado_desconocido_el_servidor_podria_seguir_trabajando"));
                return;
            }
            syncView.showBatch(batch);
            if ("completado".equals(batch.estado())) reloadYearbook();
        }));
    }

    private VBox aboutPage() {
        var loader = new FXMLLoader(getClass().getResource("fxml/about.fxml"), Texts.bundle());
        try {
            VBox page = loader.load();
            for (String icon : new String[]{"book", "students", "wand", "settings", "keyboard"}) {
                Label heading = (Label) loader.getNamespace().get(icon);
                heading.setGraphic(Icons.create(icon, "sync-symbol"));
            }
            return page;
        } catch (IOException failure) {
            throw new IllegalStateException(tr("no_se_pudo_abrir_acerca_de"), failure);
        }
    }

    public void startMonitoring() {
        readingSettings = true;
        CompletableFuture.supplyAsync(() -> {
            try {
                return ApiConfiguration.readUrl(ApiConfiguration.settingsFile(), baseUrl);
            } catch (IOException | IllegalArgumentException ignored) {
                return baseUrl;
            }
        }).thenAccept(saved -> Platform.runLater(() -> {
            if (!readingSettings) return;
            readingSettings = false;
            boolean changed = !saved.equals(baseUrl);
            baseUrl = saved;
            if (changed && studentsController != null) studentsController.refreshApiSource();
            if (settings != null) {
                settings.setDisable(false);
                apiUrl.setText(baseUrl);
            }
            checkConnection();
        }));
        refreshConnection.setDisable(true);
        monitor.setCycleCount(Timeline.INDEFINITE);
        monitor.play();
    }

    public void stopMonitoring() {
        monitor.stop();
        readingSettings = false;
        checking = false;
        requestSequence++;
        previewSequence++;
    }

    @FXML
    private void checkConnection() {
        if (checking || readingSettings) return;
        long request = ++requestSequence;
        ApiConfiguration configuration;
        try {
            configuration = ApiConfiguration.parse(baseUrl);
        } catch (IllegalArgumentException exception) {
            showStatus(new ApiClient.HealthCheck(ApiClient.State.ERROR, tr("configuracion_invalida"),
                    exception.getMessage(), null, ""));
            return;
        }
        checking = true;
        connectionStatus.setText(tr("comprobando_conexion"));
        connectionStatus.setGraphic(new ProgressIndicator());
        connectionStatus.pseudoClassStateChanged(CHECKING, true);
        setConnectionColors(false, false, false);
        connectionDetail.setText(tr("consultando_fastapi"));
        connectionSecondary.setText(tr("esperando_respuesta"));
        refreshConnection.setDisable(true);
        if (showActiveCheckInSettings()) settingsView.checking(baseUrl, baseUrl);
        apiClient.checkHealth(configuration).thenAccept(status -> Platform.runLater(() -> {
            // Una comprobación anterior podría mostrar el estado de otra dirección de la API.
            if (request != requestSequence) return;
            checking = false;
            showStatus(status);
        }));
    }

    private void setConnectionColors(boolean online, boolean warning, boolean offline) {
        connectionStatus.pseudoClassStateChanged(ONLINE, online);
        connectionStatus.pseudoClassStateChanged(WARNING, warning);
        connectionStatus.pseudoClassStateChanged(OFFLINE, offline);
    }

    private void showStatus(ApiClient.HealthCheck status) {
        if (lastHealth == null || lastHealth.state() != status.state()) {
            String state = switch (status.state()) {
                case AVAILABLE -> "Conectada";
                case DEGRADED -> "Servicio degradado";
                case DISCONNECTED -> "Desconectada";
                case ERROR -> "Error de conexión";
            };
            AppLog.event(status.available() ? java.util.logging.Level.INFO : java.util.logging.Level.WARNING,
                    "FastAPI", state, null);
        }
        lastHealth = status;
        lastChecked = java.time.Instant.now();
        renderStatus(status);
    }

    private void renderStatus(ApiClient.HealthCheck status) {
        connectionStatus.pseudoClassStateChanged(CHECKING, false);
        connectionStatus.setGraphic(Icons.create(switch (status.state()) {
            case AVAILABLE -> "check";
            case DEGRADED -> "warning";
            case DISCONNECTED, ERROR -> "disconnected";
        }, "connection-icon"));
        if (status.state() == ApiClient.State.AVAILABLE) {
            connectionStatus.setText(tr("api_disponible"));
            connectionDetail.setText("FastAPI v" + status.health().version());
            connectionSecondary.setText(tr("postgresql_y_basex_disponibles"));
        } else if (status.state() == ApiClient.State.DEGRADED) {
            connectionStatus.setText(tr("api_degradada"));
            connectionDetail.setText(tr("fastapi_responde"));
            var unavailable = status.health().servicios().stream().filter(service -> !service.available())
                    .map(service -> serviceName(service.nombre())).toList();
            connectionSecondary.setText((unavailable.size() == 1 ? tr("no_disponible") : tr("no_disponibles"))
                    + String.join(" + ", unavailable));
        } else if (status.state() == ApiClient.State.ERROR) {
            connectionStatus.setText(tr("error_de_api"));
            connectionDetail.setText(status.label());
            connectionSecondary.setText(tr("revisa_configuracion"));
        } else {
            connectionStatus.setText(tr("api_desconectada"));
            connectionDetail.setText(tr("no_se_pudo_conectar"));
            connectionSecondary.setText(tr("comprueba_la_conexion"));
        }
        setConnectionColors(status.state() == ApiClient.State.AVAILABLE,
                status.state() == ApiClient.State.DEGRADED, status.state() == ApiClient.State.DISCONNECTED
                        || status.state() == ApiClient.State.ERROR);
        refreshConnection.setDisable(false);
        if (showActiveCheckInSettings()) showSettingsResult(status, lastChecked, baseUrl);
    }

    private boolean showActiveCheckInSettings() {
        if (testConnection == null || testConnection.isDisabled()) return false;
        try {
            return matchesActiveUrl(ApiConfiguration.parse(apiUrl.getText()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private boolean matchesActiveUrl(ApiConfiguration candidate) {
        try {
            return candidate.equals(ApiConfiguration.parse(baseUrl));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private void showSettingsResult(ApiClient.HealthCheck result, java.time.Instant checked, String address) {
        settingsView.showStatus(baseUrl, address, result, checked);
        if (result == null) return;
        var detail = new java.util.StringJoiner("\n");
        if (!result.detail().isBlank()) detail.add(result.detail());
        if (result.health() != null) {
            detail.add(tr("version") + result.health().version() + " · " + result.health().entorno());
            for (var service : result.health().servicios()) {
                String latency = service.latenciaMs() == null ? "" : " · %.1f ms".formatted(service.latenciaMs());
                detail.add(serviceName(service.nombre()) + " · " + (service.available() ? tr("disponible") : tr("no_disponible_2")) + latency);
            }
        }
        settingsResult.setText(detail.toString());
    }

    private static String serviceName(String name) {
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "postgresql" -> "PostgreSQL";
            case "basex" -> "BaseX";
            default -> tr("servicio");
        };
    }
}
