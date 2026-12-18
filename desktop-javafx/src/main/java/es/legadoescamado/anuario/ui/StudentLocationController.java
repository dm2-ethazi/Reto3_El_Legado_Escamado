package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.api.ApiFailure;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import es.legadoescamado.anuario.characters.LocationRepository;
import es.legadoescamado.anuario.characters.MagicRepository.MagicException;
import es.legadoescamado.anuario.characters.MagicRepository.Failure;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;

import static es.legadoescamado.anuario.ui.StudentDetailController.setShown;

/** Gestiona la consulta y edición de la ubicación y el ciclo de vida del mapa de la ficha. */
public final class StudentLocationController {
    private static final Object BROWSER = new Object();
    @FXML private ScrollPane scroll;
    @FXML private VBox content;
    @FXML private FlowPane formActions;
    private final Label feedback = text("");
    private LocationRepository repository;
    private Consumer<CharacterProfile> updated;
    private CharacterProfile member;
    private Ubicacion place;
    private LocationMap map;
    private Stage expandedMap;
    private boolean active, ready, busy, editing, conflict;
    private boolean demo;
    private long request;
    private Field name, latitude, longitude;

    public static void configureBrowser(Scene scene, Consumer<String> open) {
        scene.getProperties().put(BROWSER, open);
    }

    void configure(LocationRepository repository, boolean demo, Consumer<CharacterProfile> updated) {
        this.repository = repository;
        this.demo = demo;
        this.updated = updated;
    }

    void showMember(CharacterProfile member) {
        request++;
        this.member = member;
        ready = editing = busy = conflict = false;
        content.setDisable(false);
        formActions.setDisable(false);
        ready = member != null && !demo;
        place = ready ? member.ubicacionMuggle() : null;
        render("");
    }

    void setActive(boolean active) {
        this.active = active;
        if (!active && expandedMap != null) expandedMap.close();
        if (map != null) map.setActive(active);
        if (active && !ready && !busy && member != null) load();
    }

    void load() {
        load("");
    }

    private void load(String notice) {
        if (repository == null) {
            render(tr("la_consulta_de_ubicacion_aun_no_esta"));
            return;
        }
        busy = true;
        render(tr("consultando_ubicacion"));
        long sequence = ++request;
        repository.findLocationProfile(member).whenComplete((result, failure) -> Platform.runLater(() -> {
            // Ignora las coordenadas recibidas si desde entonces se inició otra consulta.
            if (sequence != request) return;
            busy = false;
            ready = failure == null && result.isPresent();
            if (ready) {
                member = result.orElseThrow();
                place = member.ubicacionMuggle();
                if (!demo) updated.accept(member);
            }
            render(ready ? notice : failure == null ? tr("el_miembro_ya_no_esta_disponible")
                    : error(failure, tr("no_se_pudo_consultar_la_ubicacion")));
        }));
    }

    private void render(String message) {
        releaseMap();
        setShown(formActions, false);
        content.getChildren().setAll(feedback);
        message(message);
        if (!ready) {
            if (!busy && repository != null && member != null) content.getChildren().add(
                    button(tr("reintentar"), "retryLocation", "sync", "", this::load));
            return;
        }
        if (place == null) {
            var empty = new VBox(heading(tr("ubicacion_no_registrada")),
                    button(tr("anadir_ubicacion"), "addLocation", "add", "students-primary", this::edit));
            empty.setId("locationEmpty");
            empty.setAlignment(Pos.CENTER);
            empty.getStyleClass().add("location-empty");
            empty.prefHeightProperty().bind(scroll.viewportBoundsProperty().map(bounds -> bounds.getHeight() * 0.80));
            content.getChildren().add(empty);
        } else renderPlace();
        scroll.setVvalue(0);
    }

    private void renderPlace() {
        var latitudeLabel = text(tr("latitud") + place.latitud().toPlainString());
        var longitudeLabel = text(tr("longitud") + place.longitud().toPlainString());
        latitudeLabel.setId("locationLatitude");
        longitudeLabel.setId("locationLongitude");
        var commands = actions(button(tr("copiar_coordenadas"), "copyLocation", "copy", "", this::copy),
                button(tr("editar_ubicacion"), "editLocation", "edit", "students-primary", this::edit),
                button(tr("eliminar_ubicacion"), "deleteLocation", "delete", "magic-danger", this::confirmDelete));
        LocationLinks.googleMaps(place).ifPresent(url -> commands.getChildren().addFirst(
                button(tr("abrir_en_google_maps"), "openLocation", "view", "", () -> open(url.toASCIIString()))));
        var panel = new VBox(heading(place.nombre()), actions(latitudeLabel, longitudeLabel), commands);
        var metadata = new FlowPane();
        metadata.getStyleClass().add("location-actions");
        if (place.updatedAt() != null && !place.updatedAt().isBlank()) {
            metadata.getChildren().add(text(tr("actualizada") + place.updatedAt()));
        }
        String origin = switch (place.origen() == null ? "" : place.origen()) {
            case "local" -> tr("edicion_local");
            case "importacion" -> tr("importacion");
            default -> place.origen() == null ? "" : place.origen().strip();
        };
        if (!origin.isEmpty()) metadata.getChildren().add(text(tr("procedencia") + origin));
        if (!metadata.getChildren().isEmpty()) panel.getChildren().add(2, metadata);
        panel.getStyleClass().add("detail-panel");
        content.getChildren().add(panel);
        if (Math.abs(place.latitud().doubleValue()) > LocationMap.MAX_LATITUDE) {
            content.getChildren().add(text(tr("la_latitud_esta_fuera_de_la_cobertura")));
        } else {
            renderMap(panel);
        }
    }

    private void renderMap(VBox details) {
        var view = new LocationMap(place);
        map = view;
        view.setAttribution(button("© OpenStreetMap contributors", "locationAttribution", "", "",
                () -> open("https://www.openstreetmap.org/copyright")));
        VBox.setVgrow(view, Priority.ALWAYS);
        var slot = new VBox();
        slot.setMinWidth(0);
        var expand = button(tr("ampliar_mapa"), "expandLocationMap", "", "", () -> {});
        var toolbar = actions(text(tr("openstreetmap_calles")),
                button(tr("acercar"), "zoomInLocation", "", "", () -> view.zoom(1)),
                button(tr("alejar"), "zoomOutLocation", "", "", () -> view.zoom(-1)),
                button(tr("centrar"), "centerLocation", "location", "", view::recenter), expand);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        var hostedPage = System.getProperty("anuario.map.google.page", System.getenv("GOOGLE_MAPS_EMBED_PAGE"));
        LocationLinks.googleEmbedPage(place, hostedPage).ifPresentOrElse(
                url -> toolbar.getChildren().add(button(tr("mapa_y_satelite_de_google"), "openGoogleEmbed", "", "",
                        () -> open(url.toASCIIString()))),
                () -> LocationLinks.googleSatellite(place).ifPresent(url -> toolbar.getChildren().add(
                        button(tr("satelite_en_google_maps"), "openGoogleSatellite", "", "", () -> open(url.toASCIIString())))));
        var card = new VBox(toolbar, view);
        card.setMinWidth(0);
        card.getStyleClass().add("location-map-card");
        view.prefHeightProperty().bind(Bindings.createDoubleBinding(() -> Math.max(0,
                        scroll.getViewportBounds().getHeight() - details.getHeight() - toolbar.getHeight()
                                - content.getInsets().getTop() - content.getInsets().getBottom()
                                - content.getSpacing() * (feedback.isManaged() ? 2 : 1) - card.getSpacing()
                                - (feedback.isManaged() ? feedback.getHeight() : 0) - 2),
                scroll.viewportBoundsProperty(), details.heightProperty(), toolbar.heightProperty(),
                content.insetsProperty(), content.spacingProperty(), card.spacingProperty(),
                feedback.managedProperty(), feedback.heightProperty()));
        slot.getChildren().add(card);
        expand.setOnAction(event -> {
            if (expandedMap == null) expandMap(slot, card, expand, view);
            else expandedMap.close();
        });
        content.getChildren().add(slot);
        view.setActive(active);
    }

    private void expandMap(VBox slot, VBox card, Button expand, LocationMap view) {
        var window = new Stage();
        window.initOwner(content.getScene().getWindow());
        window.initModality(Modality.WINDOW_MODAL);
        window.setTitle(tr("mapa_de_ubicacion"));
        window.setMinWidth(520);
        window.setMinHeight(380);
        slot.getChildren().remove(card);
        expand.setText(tr("cerrar_mapa_ampliado"));
        var root = new VBox(card);
        VBox.setVgrow(card, Priority.ALWAYS);
        var scene = new Scene(root, 900, 600);
        ResponsiveLayout.configureScene(scene);
        for (String css : List.of("students", "student-detail", "student-location")) {
            scene.getStylesheets().add(getClass().getResource("css/" + css + ".css").toExternalForm());
        }
        window.setScene(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F11) window.setFullScreen(!window.isFullScreen());
            else if (event.getCode() == KeyCode.ESCAPE && !window.isFullScreen()) window.close();
            else return;
            event.consume();
        });
        window.setOnHidden(event -> {
            root.getChildren().remove(card);
            card.getStyleClass().remove("location-map-expanded");
            slot.getChildren().add(card);
            expand.setText(tr("ampliar_mapa"));
            expandedMap = null;
            if (active && map == view) expand.requestFocus();
        });
        card.getStyleClass().add("location-map-expanded");
        expandedMap = window;
        window.show();
        view.requestFocus();
    }

    private void releaseMap() {
        if (map != null) map.setActive(false);
        if (expandedMap != null) expandedMap.close();
        map = null;
    }

    @SuppressWarnings("unchecked")
    private void open(String url) {
        var browser = (Consumer<String>) content.getScene().getProperties().get(BROWSER);
        if (browser == null) {
            message(tr("el_navegador_del_sistema_no_esta_disponible"));
            return;
        }
        try {
            browser.accept(url);
        } catch (RuntimeException error) {
            message(tr("no_se_pudo_abrir_el_navegador"));
        }
    }

    private void copy() {
        var clipboard = new ClipboardContent();
        clipboard.putString(place.coordinates());
        message(Clipboard.getSystemClipboard().setContent(clipboard)
                ? tr("coordenadas_copiadas") : tr("no_se_pudieron_copiar_las_coordenadas"));
    }

    private void edit() {
        if (busy) return;
        editing = true;
        conflict = false;
        releaseMap();
        name = field(tr("nombre_del_lugar"), "locationName", place == null ? "" : place.nombre());
        latitude = field(tr("latitud_2"), "locationLat", place == null ? "" : place.latitud().toPlainString());
        longitude = field(tr("longitud_2"), "locationLon", place == null ? "" : place.longitud().toPlainString());
        var form = new VBox(heading(place == null ? tr("anadir_ubicacion") : tr("editar_ubicacion")),
                text(tr("usa_punto_o_coma_decimal_sin_separadores")),
                name.box(), latitude.box(), longitude.box(), feedback);
        form.getStyleClass().add("detail-panel");
        content.getChildren().setAll(form);
        message("");
        formActions.getChildren().setAll(button(tr("cancelar"), "cancelLocation", "cancel", "", () -> leave(() -> {})),
                button(place == null ? tr("guardar_ubicacion") : tr("guardar_cambios"), "saveLocation", "save",
                        "students-primary", this::validateAndSave));
        setShown(formActions, true);
        scroll.setVvalue(0);
        name.input().requestFocus();
    }

    private void validateAndSave() {
        if (busy || conflict) return;
        var placeName = validate(name, Ubicacion::placeName);
        var lat = validate(latitude, value -> Ubicacion.coordinate(value, 90));
        var lon = validate(longitude, value -> Ubicacion.coordinate(value, 180));
        if (placeName == null || lat == null || lon == null) {
            (placeName == null ? name : lat == null ? latitude : longitude).input().requestFocus();
            return;
        }
        var updated = new Ubicacion(lat, lon, placeName);
        if (place != null && changes(place, updated).isEmpty()) {
            message(tr("no_hay_cambios_que_guardar"));
            return;
        }
        Runnable save = () -> submit(repository.changeLocation(member, place, updated));
        ConfirmationDialog.ask(content, new ConfirmationDialog.Spec(
                place == null ? tr("anadir_ubicacion") : tr("guardar_cambios_de_ubicacion"),
                tr("revisa_los_cambios_antes_de_guardarlos"), "save", member,
                place == null ? List.of(updated.nombre(), updated.coordinates()) : changes(place, updated),
                ConfirmationDialog.Kind.NORMAL, tr("confirmar_cambios")), save);
    }

    static List<String> changes(Ubicacion before, Ubicacion after) {
        var result = new ArrayList<String>();
        change(result, tr("nombre_del_lugar"), before.nombre(), after.nombre());
        change(result, tr("latitud_2"), before.latitud().toPlainString(), after.latitud().toPlainString());
        change(result, tr("longitud_2"), before.longitud().toPlainString(), after.longitud().toPlainString());
        return result;
    }

    private static void change(List<String> result, String field, String before, String after) {
        if (!before.equals(after)) result.add(field + ": " + before + " → " + after);
    }

    private void confirmDelete() {
        if (busy) return;
        ConfirmationDialog.ask(content, new ConfirmationDialog.Spec(tr("eliminar_ubicacion"),
                tr("se_eliminara_exclusivamente_la_ubicacion_muggle_de"), "delete", member,
                List.of(place.nombre(), place.coordinates()), ConfirmationDialog.Kind.DESTRUCTIVE, tr("confirmar_eliminacion")),
                () -> submit(repository.changeLocation(member, place, null)));
    }

    private void submit(CompletionStage<CharacterProfile> operation) {
        busy = true;
        content.setDisable(true);
        formActions.setDisable(true);
        message(tr("guardando"));
        long sequence = ++request;
        operation.whenComplete((saved, failure) -> Platform.runLater(() -> {
            if (sequence != request) return;
            busy = false;
            content.setDisable(false);
            formActions.setDisable(false);
            if (failure == null) {
                member = saved;
                place = saved.ubicacionMuggle();
                editing = false;
                render(place == null ? tr("ubicacion_eliminada") : tr("ubicacion_guardada"));
                updated.accept(saved);
            } else {
                message(error(failure, tr("no_se_pudo_guardar_el_cambio_puedes")));
                if (isConflict(failure)) {
                    if (editing) offerReview();
                    else load(feedback.getText());
                }
            }
        }));
    }

    private void offerReview() {
        conflict = true;
        formActions.getChildren().getLast().setDisable(true);
        var current = text("");
        var review = button(tr("consultar_ubicacion_vigente"), "reviewLocation", "view", "", () -> {});
        var useVersion = button(tr("revisar_borrador_sobre_esta_version"), "reviewLocationDraft", "edit", "", () -> {});
        setShown(useVersion, false);
        review.setOnAction(event -> {
            long sequence = request;
            review.setDisable(true);
            repository.findLocationProfile(member).whenComplete((result, failure) -> Platform.runLater(() -> {
                if (sequence != request || !editing) return;
                current.setText(failure == null ? result.map(profile -> {
                    var value = profile.ubicacionMuggle();
                    return value == null ? tr("actualmente_no_hay_ubicacion_registrada")
                            : value.nombre() + " · " + value.coordinates();
                }).orElse(tr("el_miembro_ya_no_esta_disponible")) : error(failure, tr("no_se_pudo_consultar_la_ubicacion")));
                setShown(useVersion, failure == null && result.isPresent());
                if (useVersion.isVisible()) useVersion.setOnAction(action -> {
                    member = result.orElseThrow();
                    place = member.ubicacionMuggle();
                    conflict = false;
                    if (!demo) updated.accept(member);
                    formActions.getChildren().getLast().setDisable(false);
                    ((VBox) content.getChildren().getFirst()).getChildren().removeAll(review, current, useVersion);
                    message(tr("revisa_el_borrador_y_confirma_los_cambios"));
                });
                review.setDisable(false);
            }));
        });
        ((VBox) content.getChildren().getFirst()).getChildren().addAll(review, current, useVersion);
    }

    private static Throwable cause(Throwable failure) {
        return ApiFailure.cause(failure);
    }

    private static boolean isConflict(Throwable failure) {
        var cause = cause(failure);
        return cause instanceof MagicException rejected && rejected.reason() == Failure.CONFLICT
                || cause instanceof ApiFailure.ResponseException response && response.failure().status() == 409;
    }

    private static String error(Throwable failure, String fallback) {
        if (cause(failure) instanceof ApiFailure.ResponseException response) return response.failure().diagnostic();
        if (cause(failure) instanceof java.net.http.HttpTimeoutException) return tr("se_agoto_el_tiempo_de_espera_del");
        if (cause(failure) instanceof IllegalStateException error) return error.getMessage();
        if (cause(failure) instanceof MagicException rejected) {
            return switch (rejected.reason()) {
                case CONFLICT -> tr("la_ubicacion_cambio_consulta_la_version_vigente");
                case STUDENT_MISSING -> new ApiFailure(404, "", "", "").userMessage();
                case UNAVAILABLE -> new ApiFailure(503, "", "", "").userMessage();
            };
        }
        return fallback;
    }

    boolean editing() { return editing; }
    boolean busy() { return busy; }
    boolean blocksClose() { return (busy && ready) || (editing && dirty()); }

    void leave(Runnable after) {
        if (busy && (editing || ready)) return;
        Runnable close = () -> {
            if (editing) {
                editing = false;
                if (conflict) { conflict = false; load(); }
                else render("");
            }
            after.run();
        };
        if (editing && dirty()) ConfirmationDialog.ask(content, new ConfirmationDialog.Spec(
                tr("descartar_cambios"), tr("los_cambios_de_la_ubicacion_aun_no"), "about", member, List.of(),
                ConfirmationDialog.Kind.WARNING, tr("descartar_cambios")), close);
        else close.run();
    }

    private boolean dirty() { return name.changed() || latitude.changed() || longitude.changed(); }

    private void message(String value) {
        feedback.setId("locationFeedback");
        feedback.setText(value);
        setShown(feedback, !value.isEmpty());
    }

    private record Field(TextField input, Label error, VBox box, String original) {
        boolean changed() { return !input.getText().equals(original); }
    }

    private static Field field(String title, String id, String initial) {
        var input = new TextField(initial);
        input.setId(id);
        var label = text(title);
        label.setLabelFor(input);
        var error = text("");
        error.setId(id + "Error");
        error.getStyleClass().add("magic-error");
        setShown(error, false);
        String instructions = switch (id) {
            case "locationName" -> tr("obligatorio_nombre_del_lugar_hasta_100_caracteres");
            case "locationLat" -> tr("obligatorio_latitud_decimal_entre_90_y_90");
            case "locationLon" -> tr("obligatorio_longitud_decimal_entre_180_y_180");
            default -> tr("introduce_un_valor_valido");
        };
        AccessibilitySupport.fieldError(input, error, instructions);
        input.textProperty().addListener((p, o, n) -> setShown(error, false));
        return new Field(input, error, new VBox(label, input, error), initial);
    }

    private static <T> T validate(Field field, Function<String, T> convert) {
        try {
            T value = convert.apply(field.input().getText());
            setShown(field.error(), false);
            return value;
        } catch (IllegalArgumentException error) {
            field.error().setText(error.getMessage());
            setShown(field.error(), true);
            return null;
        }
    }

    private Button button(String text, String id, String icon, String style, Runnable action) {
        var button = new Button(text);
        if (!icon.isEmpty()) button.setGraphic(Icons.create(icon, "detail-action-icon"));
        button.setId(id);
        button.getStyleClass().addAll("students-action", "magic-action");
        if (!style.isEmpty()) button.getStyleClass().add(style);
        if (repository == null && java.util.Set.of("addLocation", "editLocation", "deleteLocation").contains(id)) {
            button.setDisable(true);
        }
        button.setOnAction(event -> action.run());
        return button;
    }

    private static FlowPane actions(Node... buttons) {
        var row = new FlowPane(buttons);
        row.getStyleClass().add("location-actions");
        return row;
    }

    private static Label heading(String title) {
        var label = text(title);
        label.getStyleClass().add("detail-field-title");
        label.setGraphic(Icons.create("location", "detail-action-icon"));
        return label;
    }

    private static Label text(String value) {
        var label = new Label(value);
        label.setWrapText(true);
        label.setMinWidth(0);
        return label;
    }
}
