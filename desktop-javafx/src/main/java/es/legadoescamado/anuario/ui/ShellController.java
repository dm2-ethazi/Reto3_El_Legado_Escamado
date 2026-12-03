package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.api.ApiClient;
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
import javafx.scene.layout.FlowPane;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.util.EnumMap;
import java.util.Map;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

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
    @FXML private VBox menu;
    @FXML private Label connectionStatus;
    @FXML private Label connectionDetail;
    @FXML private Label connectionSecondary;
    @FXML private Button refreshConnection;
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
    private Label settingsResult;
    private Label settingsFeedback;
    private Button testConnection;
    private TextField apiUrl;
    private ApiClient.HealthCheck lastHealth;
    private java.time.Instant lastChecked;
    private Section activeSection;
    private Node studentsView;
    private StudentsController studentsController;
    private final ReadOnlyStringWrapper windowTitle = new ReadOnlyStringWrapper();

    public ReadOnlyStringProperty windowTitleProperty() {
        return windowTitle.getReadOnlyProperty();
    }

    @FXML
    private void initialize() {
        ResponsiveLayout.bindShell(shell, sidebar, mainArea);
        ResponsiveLayout.coverTopRight(mainArea, mainBackground);
        shell.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            keyboardInput = true;
            navigation.values().forEach(item ->
                    item.pseudoClassStateChanged(KEYBOARD_FOCUS, item.isFocused()));
        });
        shell.addEventFilter(MouseEvent.ANY, event -> {
            keyboardInput = false;
            navigation.values().forEach(item -> item.pseudoClassStateChanged(KEYBOARD_FOCUS, false));
        });
        ToggleGroup group = new ToggleGroup();
        for (Section section : Section.values()) {
            ToggleButton item = new ToggleButton(section.title, Icons.create(section.icon, "nav-icon"));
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
            menu.getChildren().add(item);
        }
        refreshConnection.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.TAB && event.isShiftDown() && !event.isControlDown()
                    && !event.isAltDown() && !event.isMetaDown()) {
                navigation.get(Section.ABOUT).requestFocus();
                event.consume();
            }
        });
        for (Section section : SHORTCUTS) {
            var title = new Label(section.title);
            title.getStyleClass().add("card-title");
            title.setWrapText(true);
            title.setTextAlignment(TextAlignment.CENTER);
            title.setAlignment(Pos.CENTER);
            title.setMaxWidth(Double.MAX_VALUE);
            title.setMinHeight(Region.USE_PREF_SIZE);
            var description = new Label(section.description);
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
            card.setAccessibleText(section.title);
            card.setAccessibleHelp("Abrir sección. Funcionalidad pendiente.");
            card.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            card.getStyleClass().add("shortcut");
            card.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            card.setOnAction(event -> {
                navigate(section);
                navigation.get(section).requestFocus();
            });
            shortcuts.getChildren().add(card);
        }
        ResponsiveLayout.bindDashboard(mainArea, hero, shortcuts);
        navigate(Section.HOME);
        connectionDetail.setMinHeight(Region.USE_PREF_SIZE);
        bindBrandLogo();
    }

    private void bindBrandLogo() {
        var crop = brandLogo.getViewport();
        double aspectRatio = crop.getWidth() / crop.getHeight();
        var preferredWidth = brandMark.widthProperty().multiply(0.74);
        brandMark.prefHeightProperty().bind(preferredWidth.divide(aspectRatio));
        // The layout can shrink the holder at short heights without shrinking the navigation.
        brandLogo.fitWidthProperty().bind(Bindings.max(1, Bindings.min(
                preferredWidth, brandMark.heightProperty().multiply(aspectRatio))));
        brandLogo.layoutXProperty().bind(brandMark.widthProperty().subtract(brandLogo.fitWidthProperty()).divide(2));
        brandLogo.layoutYProperty().bind(brandMark.heightProperty()
                .subtract(brandLogo.fitWidthProperty().divide(aspectRatio)).divide(2));
    }

    private void navigate(Section section) {
        if (section != activeSection && studentsController != null && studentsController.hasForm()) {
            navigation.get(activeSection).setSelected(true);
            studentsController.leaveForm(() -> showSection(section));
            return;
        }
        showSection(section);
    }

    private void showSection(Section section) {
        navigation.get(section).setSelected(true);
        if (activeSection == section) {
            return;
        }
        activeSection = section;
        windowTitle.set("Anuario Digital — " + (section == Section.HOME ? "Principal" : section.title));
        Node content = switch (section) {
            case HOME -> dashboard;
            case STUDENTS -> studentsPage();
            case SETTINGS -> settingsPage();
            case ABOUT -> page(section, paragraph("Reto 03 · El Legado Escamado"));
            default -> page(section, paragraph("Funcionalidad pendiente de implementación."));
        };
        boolean showingStudents = section == Section.STUDENTS;
        if (showingStudents) {
            windowTitle.set("Anuario Digital — " + studentsController.sectionTitleProperty().get());
        }
        viewport.setVisible(!showingStudents);
        viewport.setManaged(!showingStudents);
        if (studentsView != null) {
            studentsView.setVisible(showingStudents);
            studentsView.setManaged(showingStudents);
        }
        if (!showingStudents) {
            viewport.setContent(content);
            viewport.setFitToHeight(section == Section.HOME);
        }
        mainBackground.setVisible(section == Section.HOME);
        viewport.setVvalue(0);
    }

    public boolean confirmMemberFormBeforeClose(Runnable close) {
        if (studentsController == null || !studentsController.blocksClose()) return false;
        showSection(Section.STUDENTS);
        studentsController.leaveForm(close);
        return true;
    }

    private Node studentsPage() {
        if (studentsView == null) {
            var loader = new FXMLLoader(getClass().getResource("students.fxml"));
            try {
                studentsView = loader.load();
                mainArea.getChildren().add(studentsView);
            } catch (IOException failure) {
                throw new IllegalStateException("No se pudo abrir la vista de Comunidad educativa", failure);
            }
            boolean demo = Boolean.parseBoolean(System.getProperty("anuario.students.demo", "false"));
            CharacterRepository repository = demo ? new MockCharacterRepository(java.nio.file.Path.of(
                    System.getProperty("anuario.students.store", "datos-locales/personajes.json")))
                    : new HttpCharacterRepository(apiClient, () -> baseUrl);
            studentsController = loader.getController();
            studentsController.sectionTitleProperty().addListener((property, previous, title) -> {
                if (activeSection == Section.STUDENTS) {
                    windowTitle.set("Anuario Digital — " + title);
                }
            });
            studentsController.open(repository, demo);
        }
        return studentsView;
    }

    private VBox settingsPage() {
        if (settings != null) return settings;
        apiUrl = new TextField(baseUrl);
        apiUrl.setId("apiUrl");
        apiUrl.getStyleClass().add("form-input");
        Label caption = new Label("URL del servidor");
        caption.setLabelFor(apiUrl);
        settingsResult = paragraph("Sin comprobaciones.");
        settingsResult.setId("apiSettingsResult");
        settingsFeedback = paragraph("");
        settingsFeedback.getStyleClass().add("form-message");
        settingsFeedback.visibleProperty().bind(settingsFeedback.textProperty().isNotEmpty());
        settingsFeedback.managedProperty().bind(settingsFeedback.visibleProperty());
        testConnection = apiButton("Probar conexión", "testApiConnection", this::previewConnection);
        Button save = apiButton("Guardar configuración", "saveApiSettings", () -> saveSettings(apiUrl.getText()));
        Button restore = apiButton("Restaurar valores predeterminados", "restoreApiSettings",
                () -> saveSettings(ApiConfiguration.DEFAULT_URL));
        var actions = new FlowPane(testConnection, save, restore);
        actions.getStyleClass().add("api-settings-actions");
        settings = page(Section.SETTINGS, paragraph("Conexión con la API"), caption, apiUrl, actions,
                settingsFeedback, settingsResult);
        settings.setDisable(readingSettings);
        apiUrl.textProperty().addListener((property, previous, current) -> {
            previewSequence++;
            testConnection.setDisable(false);
            showSettingsResult(lastHealth, lastChecked, baseUrl);
        });
        showSettingsResult(lastHealth, lastChecked, baseUrl);
        return settings;
    }

    private Button apiButton(String label, String id, Runnable action) {
        Button button = new Button(label);
        button.setId(id);
        button.getStyleClass().add("action-button");
        button.setOnAction(event -> action.run());
        return button;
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
        settingsResult.setText("Comprobando conexión…");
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
            apiUrl.requestFocus();
            return null;
        }
    }

    private void saveSettings(String value) {
        ApiConfiguration configuration = parseDraft(value);
        if (configuration == null || saving) return;
        ConfirmationDialog.ask(apiUrl, new ConfirmationDialog.Spec("Guardar configuración",
                "La aplicación usará esta dirección en los próximos arranques.", "settings", null,
                java.util.List.of(configuration.baseUrl().toString()),
                ConfirmationDialog.Kind.WARNING, "Confirmar cambio"), () -> {
            saving = true;
            settings.setDisable(true);
            CompletableFuture.runAsync(() -> {
                try {
                    configuration.save(ApiConfiguration.settingsFile());
                } catch (IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
            }).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                saving = false;
                settings.setDisable(false);
                if (failure != null) {
                    settingsFeedback.setText("No se pudo guardar la configuración.");
                    return;
                }
                baseUrl = configuration.baseUrl().toString();
                if (studentsController != null) studentsController.refreshApiSource();
                lastHealth = null;
                lastChecked = null;
                apiUrl.setText(baseUrl);
                previewSequence++;
                checking = false;
                settingsFeedback.setText("Configuración guardada.");
                checkConnection();
            }));
        });
    }
    private VBox page(Section section, Node... body) {
        Label title = new Label(section.title);
        title.getStyleClass().add("page-title");
        title.setWrapText(true);
        VBox page = new VBox(title);
        page.getStyleClass().add("section-page");
        page.getChildren().addAll(body);
        return page;
    }

    private Label paragraph(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        return label;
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
            baseUrl = saved;
            if (studentsController != null) studentsController.refreshApiSource();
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
            showStatus(new ApiClient.HealthCheck(ApiClient.State.ERROR, "Configuración inválida",
                    exception.getMessage(), null, ""));
            return;
        }
        checking = true;
        connectionStatus.setText("Comprobando conexión…");
        connectionStatus.setGraphic(new ProgressIndicator());
        connectionStatus.pseudoClassStateChanged(CHECKING, true);
        setConnectionColors(false, false, false);
        connectionDetail.setText("Consultando FastAPI...");
        connectionSecondary.setText("Esperando respuesta.");
        refreshConnection.setDisable(true);
        if (showActiveCheckInSettings()) settingsResult.setText("Comprobando conexión…");
        apiClient.checkHealth(configuration).thenAccept(status -> Platform.runLater(() -> {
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
        lastHealth = status;
        lastChecked = java.time.Instant.now();
        connectionStatus.pseudoClassStateChanged(CHECKING, false);
        connectionStatus.setGraphic(Icons.create(switch (status.state()) {
            case AVAILABLE -> "check";
            case DEGRADED -> "warning";
            case DISCONNECTED, ERROR -> "disconnected";
        }, "connection-icon"));
        if (status.state() == ApiClient.State.AVAILABLE) {
            connectionStatus.setText("API disponible");
            connectionDetail.setText("FastAPI v" + status.health().version());
            connectionSecondary.setText("PostgreSQL y BaseX disponibles.");
        } else if (status.state() == ApiClient.State.DEGRADED) {
            connectionStatus.setText("API degradada");
            connectionDetail.setText("FastAPI responde.");
            var unavailable = status.health().servicios().stream().filter(service -> !service.available())
                    .map(service -> serviceName(service.nombre())).toList();
            connectionSecondary.setText((unavailable.size() == 1 ? "No disponible: " : "No disponibles: ")
                    + String.join(" + ", unavailable));
        } else {
            connectionStatus.setText("API desconectada");
            connectionDetail.setText("No se pudo conectar.");
            connectionSecondary.setText("Comprueba la conexión.");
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
        if (result == null) {
            settingsResult.setText("Sin comprobaciones.");
            return;
        }
        var detail = new java.util.StringJoiner("\n");
        detail.add(result.label()).add(address)
                .add("Última comprobación · " + java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
                        .withZone(java.time.ZoneId.systemDefault()).format(checked));
        if (!result.detail().isBlank()) detail.add(result.detail());
        if (result.health() != null) {
            detail.add("Versión " + result.health().version() + " · " + result.health().entorno());
            for (var service : result.health().servicios()) {
                String latency = service.latenciaMs() == null ? "" : " · %.1f ms".formatted(service.latenciaMs());
                detail.add(serviceName(service.nombre()) + " · " + (service.available() ? "Disponible" : "No disponible") + latency);
            }
        }
        settingsResult.setText(detail.toString());
    }

    private static String serviceName(String name) {
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "postgresql" -> "PostgreSQL";
            case "basex" -> "BaseX";
            default -> "Servicio";
        };
    }
}
