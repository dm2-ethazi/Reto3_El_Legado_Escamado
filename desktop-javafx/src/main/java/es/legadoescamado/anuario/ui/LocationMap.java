package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/** Dibuja el mapa por teselas y recalcula la posición del marcador al desplazar o ampliar la vista. */
final class LocationMap extends StackPane {
    private static final int TILE = 256;
    static final double MAX_LATITUDE = 85.05112878;
    private final Canvas canvas = new Canvas();
    private final javafx.beans.binding.DoubleExpression scale = ResponsiveLayout.scale(this);
    private final Label status = new Label(tr("cargando_mapa"));
    private final PauseTransition refresh = new PauseTransition(Duration.millis(180));
    private final HashMap<MapTiles.Tile, Image> images = new HashMap<>();
    private final Set<MapTiles.Tile> pending = new HashSet<>(), failed = new HashSet<>();
    private final Ubicacion location;
    private int zoom = 15;
    private double centerX, centerY, lastX, lastY;
    private long lastWheelZoom;
    private boolean active;

    LocationMap(Ubicacion location) {
        this.location = location;
        setId("locationMap");
        setAccessibleRole(javafx.scene.AccessibleRole.IMAGE_VIEW);
        setAccessibleRoleDescription(tr("mapa_interactivo"));
        setAccessibleText(tr("mapa_de") + location.nombre() + tr("coordenadas") + location.coordinates());
        AccessibilitySupport.describe(this, tr("usa_las_flechas_para_desplazar_el_mapa"));
        setFocusTraversable(true);
        setMinWidth(0);
        getStyleClass().add("location-map");
        status.setWrapText(true);
        status.getStyleClass().add("location-map-status");
        status.setMouseTransparent(true);
        canvas.setMouseTransparent(true);
        canvas.setManaged(false);
        canvas.widthProperty().bind(widthProperty().subtract(2).map(value -> Math.max(0, value.doubleValue())));
        canvas.heightProperty().bind(heightProperty().subtract(2).map(value -> Math.max(0, value.doubleValue())));
        canvas.relocate(1, 1);
        var clip = new javafx.scene.shape.Rectangle();
        clip.widthProperty().bind(canvas.widthProperty());
        clip.heightProperty().bind(canvas.heightProperty());
        clip.arcWidthProperty().bind(scale.multiply(8));
        clip.arcHeightProperty().bind(clip.arcWidthProperty());
        canvas.setClip(clip);
        getChildren().addAll(canvas, status);
        widthProperty().addListener((p, o, n) -> schedule());
        heightProperty().addListener((p, o, n) -> schedule());
        refresh.setOnFinished(event -> draw(true));
        setOnMousePressed(event -> {
            if (event.getTarget() != this || event.getButton() != MouseButton.PRIMARY) return;
            requestFocus();
            lastX = event.getX();
            lastY = event.getY();
        });
        setOnMouseDragged(event -> {
            if (event.getTarget() != this || !event.isPrimaryButtonDown()) return;
            move(lastX - event.getX(), lastY - event.getY());
            lastX = event.getX();
            lastY = event.getY();
        });
        setOnScroll(event -> {
            if (event.getDeltaY() == 0 || event.getTarget() != this) return;
            long now = System.nanoTime();
            if (now - lastWheelZoom >= 120_000_000L) {
                zoom(event.getDeltaY() > 0 ? 1 : -1);
                lastWheelZoom = now;
            }
            event.consume();
        });
        setOnKeyPressed(event -> {
            KeyCode key = event.getCode();
            switch (key) {
                case LEFT -> move(-TILE / 4.0, 0);
                case RIGHT -> move(TILE / 4.0, 0);
                case UP -> move(0, -TILE / 4.0);
                case DOWN -> move(0, TILE / 4.0);
                case ADD, PLUS, EQUALS -> zoom(1);
                case SUBTRACT, MINUS -> zoom(-1);
                case HOME -> recenter();
                default -> { return; }
            }
            event.consume();
        });
        recenter();
    }

    void setActive(boolean value) {
        active = value;
        if (value) schedule();
        else refresh.stop();
    }

    void setAttribution(javafx.scene.Node attribution) {
        setAlignment(attribution, javafx.geometry.Pos.BOTTOM_RIGHT);
        attribution.getStyleClass().add("location-attribution");
        getChildren().add(attribution);
    }

    void zoom(int delta) {
        int next = Math.clamp(zoom + delta, 2, 19);
        if (zoom == next) return;
        zoom = next;
        failed.clear();
        schedule();
    }

    void recenter() {
        centerX = x(location.longitud().doubleValue());
        centerY = y(location.latitud().doubleValue());
        failed.clear();
        schedule();
    }

    private void move(double dx, double dy) {
        double world = (double) TILE * (1 << zoom);
        centerX = ((centerX + dx / world) % 1 + 1) % 1;
        centerY = Math.clamp(centerY + dy / world, 0, 1);
        schedule();
    }

    private void schedule() {
        if (!active) return;
        draw(false);
        refresh.playFromStart();
    }

    private void draw(boolean fetch) {
        if (!active || getWidth() < 1 || getHeight() < 1) return;
        var graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth(), height = canvas.getHeight();
        graphics.clearRect(0, 0, width, height);
        if (!Boolean.parseBoolean(System.getProperty("anuario.map.online", "true"))) {
            status.setText(tr("mapa_no_disponible_las_coordenadas_siguen_disponibles"));
            status.setVisible(true);
            return;
        }
        int side = 1 << zoom;
        double world = (double) TILE * side;
        double left = centerX * world - width / 2, top = centerY * world - height / 2;
        boolean available = false, missing = false, waiting = false;
        var visible = new HashSet<MapTiles.Tile>();
        for (int row = Math.max(0, (int) Math.floor(top / TILE)); row < side && row * TILE < top + height; row++) {
            for (int column = (int) Math.floor(left / TILE); column * TILE < left + width; column++) {
                var tile = new MapTiles.Tile(zoom, Math.floorMod(column, side), row);
                visible.add(tile);
                var image = images.get(tile);
                if (image != null) {
                    graphics.drawImage(image, column * TILE - left, row * TILE - top);
                    available = true;
                } else {
                    if (failed.contains(tile)) missing = true;
                    else {
                        waiting = true;
                        if (fetch && pending.add(tile)) load(tile);
                    }
                }
            }
        }
        if (images.size() > 96) images.keySet().retainAll(visible);
        failed.retainAll(visible);
        if (available) {
            var marker = markerPosition();
            double radius = 7 * scale.get();
            graphics.setFill(Color.web("#A24F41"));
            graphics.setStroke(Color.WHITE);
            graphics.fillOval(marker.getX() - radius, marker.getY() - radius, 2 * radius, 2 * radius);
            graphics.strokeOval(marker.getX() - radius, marker.getY() - radius, 2 * radius, 2 * radius);
        }
        status.setVisible(missing || waiting);
        status.setText(waiting ? (available ? tr("cargando_teselas") : tr("cargando_mapa"))
                : available ? tr("mapa_parcialmente_disponible") : tr("mapa_no_disponible_las_coordenadas_siguen_disponibles"));
        StackPane.setAlignment(status, available ? javafx.geometry.Pos.TOP_CENTER : javafx.geometry.Pos.CENTER);
    }

    Point2D markerPosition() {
        double world = (double) TILE * (1 << zoom);
        double dx = (x(location.longitud().doubleValue()) - centerX) * world;
        dx -= Math.rint(dx / world) * world;
        double dy = (y(location.latitud().doubleValue()) - centerY) * world;
        return new Point2D(canvas.getWidth() / 2 + dx, canvas.getHeight() / 2 + dy);
    }

    private void load(MapTiles.Tile tile) {
        MapTiles.get(tile).thenApplyAsync(bytes -> new Image(new ByteArrayInputStream(bytes)))
                .whenComplete((image, failure) -> Platform.runLater(() -> {
            pending.remove(tile);
            if (!active) return;
            if (failure != null || image.isError()) failed.add(tile);
            else images.put(tile, image);
            draw(false);
        }));
    }

    static double x(double longitude) { return (longitude + 180) / 360; }

    static double y(double latitude) {
        double sine = Math.sin(Math.toRadians(Math.clamp(latitude, -MAX_LATITUDE, MAX_LATITUDE)));
        return 0.5 - Math.log((1 + sine) / (1 - sine)) / (4 * Math.PI);
    }
}
