package es.legadoescamado.anuario.ui;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.Comparator;

/** Calcula el movimiento y el tamaño de la ventana con coordenadas de pantalla y el área útil de cada monitor. */
final class WindowManager {
    private static final double RESIZE_MARGIN = 5;
    private final Stage stage;
    private final Node caption;
    private final ReadOnlyBooleanWrapper maximized = new ReadOnlyBooleanWrapper();
    private Rectangle2D restoredBounds;
    private Rectangle2D pressBounds;
    private double pressX;
    private double pressY;
    private Edge resizeEdge = Edge.NONE;

    WindowManager(Stage stage, Node caption) {
        this.stage = stage;
        this.caption = caption;
        var scene = stage.getScene();
        stage.fullScreenProperty().addListener((property, before, fullScreen) -> {
            resizeEdge = Edge.NONE;
            pressBounds = null;
            scene.setCursor(Cursor.DEFAULT);
        });
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> scene.setCursor(edgeAt(event).cursor));
        scene.addEventFilter(MouseEvent.MOUSE_EXITED, event -> {
            if (resizeEdge == Edge.NONE) {
                scene.setCursor(Cursor.DEFAULT);
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                resizeEdge = edgeAt(event);
                if (resizeEdge != Edge.NONE) {
                    rememberPress(event);
                    event.consume();
                }
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (resizeEdge != Edge.NONE) {
                resize(event);
                event.consume();
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (resizeEdge != Edge.NONE && event.getButton() == MouseButton.PRIMARY) {
                resizeEdge = Edge.NONE;
                scene.setCursor(edgeAt(event).cursor);
                event.consume();
            }
        });
        caption.setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                rememberPress(event);
            }
        });
        caption.setOnMouseDragged(this::move);
        caption.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && event.isStillSincePress()) {
                toggleMaximize();
            }
        });
    }

    ReadOnlyBooleanProperty maximizedProperty() {
        return maximized.getReadOnlyProperty();
    }

    void toggleMaximize() {
        if (stage.isFullScreen()) {
            return;
        }
        if (maximized.get()) {
            var area = monitorFor(restoredBounds).getVisualBounds();
            double width = Math.min(restoredBounds.getWidth(), area.getWidth());
            double height = Math.min(restoredBounds.getHeight(), area.getHeight());
            setBounds(new Rectangle2D(
                    clamp(restoredBounds.getMinX(), area.getMinX(), area.getMaxX() - width),
                    clamp(restoredBounds.getMinY(), area.getMinY(), area.getMaxY() - height), width, height));
            maximized.set(false);
        } else if (stage.isResizable()) {
            restoredBounds = bounds();
            setBounds(monitorFor(restoredBounds).getVisualBounds());
            maximized.set(true);
            stage.getScene().setCursor(Cursor.DEFAULT);
        }
    }

    private void rememberPress(MouseEvent event) {
        pressBounds = bounds();
        pressX = event.getScreenX();
        pressY = event.getScreenY();
    }

    private void move(MouseEvent event) {
        if (stage.isFullScreen() || !event.isPrimaryButtonDown() || event.isStillSincePress() || pressBounds == null) {
            return;
        }
        var area = monitorFor(new Rectangle2D(event.getScreenX(), event.getScreenY(), 1, 1)).getVisualBounds();
        if (maximized.get()) {
            double fraction = (pressX - pressBounds.getMinX()) / pressBounds.getWidth();
            double offsetY = pressY - pressBounds.getMinY();
            double width = Math.min(restoredBounds.getWidth(), area.getWidth());
            double height = Math.min(restoredBounds.getHeight(), area.getHeight());
            pressX = event.getScreenX();
            pressY = event.getScreenY();
            pressBounds = new Rectangle2D(pressX - width * fraction, pressY - offsetY, width, height);
            stage.setWidth(width);
            stage.setHeight(height);
            maximized.set(false);
        }
        // Deja visible parte de la barra para poder arrastrar la ventana incluso entre monitores.
        double visible = caption.getLayoutBounds().getHeight();
        stage.setX(clamp(pressBounds.getMinX() + event.getScreenX() - pressX,
                area.getMinX() - stage.getWidth() + visible, area.getMaxX() - visible));
        stage.setY(clamp(pressBounds.getMinY() + event.getScreenY() - pressY, area.getMinY(), area.getMaxY() - visible));
    }

    private void resize(MouseEvent event) {
        double dx = event.getScreenX() - pressX;
        double dy = event.getScreenY() - pressY;
        double width = clamp(pressBounds.getWidth() + resizeEdge.x * dx, stage.getMinWidth(), stage.getMaxWidth());
        double height = clamp(pressBounds.getHeight() + resizeEdge.y * dy, stage.getMinHeight(), stage.getMaxHeight());
        double x = resizeEdge.x < 0 ? pressBounds.getMaxX() - width : pressBounds.getMinX();
        double y = resizeEdge.y < 0 ? pressBounds.getMaxY() - height : pressBounds.getMinY();
        setBounds(new Rectangle2D(x, y, width, height));
    }

    private Edge edgeAt(MouseEvent event) {
        if (stage.isFullScreen() || maximized.get() || stage.isMaximized() || !stage.isResizable()) {
            return Edge.NONE;
        }
        double x = event.getSceneX();
        double y = event.getSceneY();
        int horizontal = x < RESIZE_MARGIN ? -1 : x >= stage.getScene().getWidth() - RESIZE_MARGIN ? 1 : 0;
        int vertical = y < RESIZE_MARGIN ? -1 : y >= stage.getScene().getHeight() - RESIZE_MARGIN ? 1 : 0;
        return Edge.GRID[vertical + 1][horizontal + 1];
    }

    private Rectangle2D bounds() {
        return new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    private void setBounds(Rectangle2D bounds) {
        stage.setX(bounds.getMinX());
        stage.setY(bounds.getMinY());
        stage.setWidth(bounds.getWidth());
        stage.setHeight(bounds.getHeight());
    }

    private static Screen monitorFor(Rectangle2D bounds) {
        return Screen.getScreensForRectangle(bounds).stream().max(Comparator.comparingDouble(screen -> {
            var monitor = screen.getBounds();
            return (Math.min(bounds.getMaxX(), monitor.getMaxX()) - Math.max(bounds.getMinX(), monitor.getMinX()))
                    * (Math.min(bounds.getMaxY(), monitor.getMaxY()) - Math.max(bounds.getMinY(), monitor.getMinY()));
        })).orElse(Screen.getPrimary());
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record Edge(int x, int y, Cursor cursor) {
        private static final Edge NONE = new Edge(0, 0, Cursor.DEFAULT);
        private static final Edge[][] GRID = {
                {new Edge(-1, -1, Cursor.NW_RESIZE), new Edge(0, -1, Cursor.N_RESIZE), new Edge(1, -1, Cursor.NE_RESIZE)},
                {new Edge(-1, 0, Cursor.W_RESIZE), NONE, new Edge(1, 0, Cursor.E_RESIZE)},
                {new Edge(-1, 1, Cursor.SW_RESIZE), new Edge(0, 1, Cursor.S_RESIZE), new Edge(1, 1, Cursor.SE_RESIZE)}
        };
    }
}
