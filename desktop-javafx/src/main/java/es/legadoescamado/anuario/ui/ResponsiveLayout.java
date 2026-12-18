package es.legadoescamado.anuario.ui;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleExpression;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.Locale;

/** Adapta la distribución a las dimensiones lógicas de JavaFX. La hoja de estilos define las medidas visuales. */
public final class ResponsiveLayout {
    public static final double CAPTION_HEIGHT = 38;
    private static final double MIN_WINDOW_WIDTH = 1000;
    private static final double MIN_WINDOW_HEIGHT = 720;
    private static final double START_CONTENT_WIDTH = 1060;
    private static final double START_CONTENT_HEIGHT = 740;
    private static final double SCREEN_FRACTION = 0.90;
    private static final double BASE_FONT_SIZE = 14;
    private static final double MIN_SCALE = 0.93;
    private static final double MAX_SCALE = 1.34;
    private static final double SCALE_RESPONSE = 0.35;
    private static final Object SCENE_SCALE = new Object();
    private static final String SCROLLBAR_CSS = ResponsiveLayout.class.getResource("css/scrollbars.css").toExternalForm();

    private static final double MIN_SIDEBAR_WIDTH = 190;
    private static final double MAX_SIDEBAR_WIDTH = 265;
    private static final double SIDEBAR_FRACTION = 0.205;
    // El ancho mínimo incluye dos tarjetas, la separación central y los márgenes laterales.
    private static final double TWO_COLUMN_WIDTH = 520;
    static final double PERSONAL_COLUMNS_WIDTH = 560;
    private static final double COMFORTABLE_GRID_WIDTH = 680;
    // Con esta altura, las filas de navegación dejan espacio para el logotipo completo.
    private static final double SHORT_HEIGHT = 820;

    private static final double HERO_HEIGHT_LIMIT = 390;
    private static final double GRID_HEIGHT_LIMIT = 660;
    private static final double GRID_WIDTH_LIMIT = 1424;
    private static final double GRID_WIDTH_FRACTION = 0.64;
    private static final double MAX_CENTERED_VERTICAL_SPACE = 300;
    private static final double HERO_SHARE_OF_EXTRA_HEIGHT = 0.38;

    private static final PseudoClass COMPACT = PseudoClass.getPseudoClass("compact");
    private static final PseudoClass DENSE_GRID = PseudoClass.getPseudoClass("dense-grid");
    private static final PseudoClass SHORT_WINDOW = PseudoClass.getPseudoClass("short-window");
    private static final PseudoClass NARROW_SIDEBAR = PseudoClass.getPseudoClass("narrow-sidebar");
    private static final PseudoClass TIGHT_SIDEBAR = PseudoClass.getPseudoClass("tight-sidebar");

    private ResponsiveLayout() {
    }

    public static void configureWindow(Stage stage, Parent root, double captionHeight) {
        var available = Screen.getPrimary().getVisualBounds();
        double width = Math.min(available.getWidth(),
                Math.clamp(available.getWidth() * SCREEN_FRACTION, MIN_WINDOW_WIDTH, START_CONTENT_WIDTH));
        double height = Math.min(available.getHeight(),
                Math.clamp(available.getHeight() * SCREEN_FRACTION, MIN_WINDOW_HEIGHT, START_CONTENT_HEIGHT + captionHeight));
        var scene = new Scene(root, width, height);
        configureScene(scene);
        stage.setScene(scene);
        var limits = new Runnable() {
            private Screen previous;

            @Override
            public void run() {
                if (!stage.isShowing() || stage.isFullScreen()) return;
                var screens = Screen.getScreensForRectangle(stage.getX() + stage.getWidth() / 2,
                        stage.getY() + stage.getHeight() / 2, 1, 1);
                var screen = screens.isEmpty() ? Screen.getPrimary() : screens.getFirst();
                if (screen.equals(previous)) return;
                previous = screen;
                var workArea = screen.getVisualBounds();
                stage.setMinWidth(Math.min(MIN_WINDOW_WIDTH, workArea.getWidth()));
                stage.setMinHeight(Math.min(MIN_WINDOW_HEIGHT, workArea.getHeight()));
                if (stage.getWidth() < stage.getMinWidth()) stage.setWidth(stage.getMinWidth());
                if (stage.getHeight() < stage.getMinHeight()) stage.setHeight(stage.getMinHeight());
            }
        };
        stage.setOnShown(event -> limits.run());
        stage.xProperty().addListener((property, previous, current) -> limits.run());
        stage.yProperty().addListener((property, previous, current) -> limits.run());
        stage.fullScreenProperty().addListener((property, before, fullScreen) -> {
            if (!fullScreen) javafx.application.Platform.runLater(limits);
        });
    }

    static void configureScene(Scene scene) {
        var scale = Bindings.createDoubleBinding(() -> {
            double space = Math.min(scene.getWidth() / START_CONTENT_WIDTH,
                    scene.getHeight() / START_CONTENT_HEIGHT);
            return Math.clamp(1 + SCALE_RESPONSE * (space - 1), MIN_SCALE, MAX_SCALE);
        }, scene.widthProperty(), scene.heightProperty());
        scene.getProperties().put(SCENE_SCALE, scale);
        scene.getRoot().styleProperty().bind(Bindings.format(Locale.ROOT, "-fx-font-size: %.2fpx;",
                scale.multiply(BASE_FONT_SIZE)));
        scene.getStylesheets().addAll(ResponsiveLayout.class.getResource("css/theme.css").toExternalForm(), SCROLLBAR_CSS);
    }

    static void stylePopup(ComboBox<?> combo) {
        stylePopup(combo, false);
    }

    static void stylePopup(ComboBox<?> combo, boolean matchControlWidth) {
        combo.skinProperty().subscribe(skin -> {
            if (skin instanceof ComboBoxListViewSkin<?> listSkin
                    && listSkin.getPopupContent() instanceof Region popup) {
                if (!popup.getStylesheets().contains(SCROLLBAR_CSS)) popup.getStylesheets().add(SCROLLBAR_CSS);
                if (matchControlWidth) {
                    // JavaFX vuelve a escribir el tamaño preferido al configurar el menú desplegable.
                    popup.minWidthProperty().bind(combo.widthProperty());
                    popup.maxWidthProperty().bind(combo.widthProperty());
                }
            }
        });
    }

    /** Aplica la escala de la escena a propiedades que CSS no dimensiona, como el ajuste de ImageView. */
    public static DoubleExpression scale(Node node) {
        return DoubleExpression.doubleExpression(node.sceneProperty()
                .flatMap(scene -> (DoubleExpression) scene.getProperties().get(SCENE_SCALE))
                .orElse(1.0));
    }

    static void bindShell(Region root, Region sidebar, Region main) {
        sidebar.prefWidthProperty().bind(Bindings.min(scale(root).multiply(MAX_SIDEBAR_WIDTH),
                Bindings.max(MIN_SIDEBAR_WIDTH, root.widthProperty().multiply(SIDEBAR_FRACTION))));
        sidebar.minWidthProperty().bind(sidebar.prefWidthProperty());
        sidebar.maxWidthProperty().bind(sidebar.prefWidthProperty());
        sidebar.widthProperty().subscribe(width -> {
            root.pseudoClassStateChanged(NARROW_SIDEBAR, width.doubleValue() < 225);
            root.pseudoClassStateChanged(TIGHT_SIDEBAR, width.doubleValue() < 198);
        });

        root.pseudoClassStateChanged(SHORT_WINDOW, root.getHeight() < SHORT_HEIGHT);
        root.heightProperty().addListener((property, before, height) ->
                root.pseudoClassStateChanged(SHORT_WINDOW, height.doubleValue() < SHORT_HEIGHT));
        main.widthProperty().addListener((property, before, width) -> applyWidthProfile(root, width.doubleValue()));
        applyWidthProfile(root, main.getWidth());
    }

    static void bindDashboard(Region main, Region hero, GridPane cards) {
        var extraHeight = Bindings.max(0, main.heightProperty().subtract(
                HERO_HEIGHT_LIMIT + GRID_HEIGHT_LIMIT + MAX_CENTERED_VERTICAL_SPACE));
        hero.maxHeightProperty().bind(extraHeight.multiply(HERO_SHARE_OF_EXTRA_HEIGHT).add(HERO_HEIGHT_LIMIT));
        cards.maxHeightProperty().bind(extraHeight.multiply(1 - HERO_SHARE_OF_EXTRA_HEIGHT).add(GRID_HEIGHT_LIMIT));
        cards.maxWidthProperty().bind(Bindings.max(GRID_WIDTH_LIMIT, main.widthProperty().multiply(GRID_WIDTH_FRACTION)));
        main.widthProperty().addListener((property, before, width) -> arrangeCards(cards, width.doubleValue()));
        arrangeCards(cards, main.getWidth());
    }

    static void coverTopRight(Region container, ImageView background) {
        var image = background.getImage();
        double aspect = image.getWidth() / image.getHeight();
        background.fitWidthProperty().bind(
                Bindings.max(container.widthProperty(), container.heightProperty().multiply(aspect)));
        background.layoutXProperty().bind(container.widthProperty().subtract(background.fitWidthProperty()));

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(container.widthProperty());
        clip.heightProperty().bind(container.heightProperty());
        container.setClip(clip);
    }

    private static void applyWidthProfile(Region root, double width) {
        root.pseudoClassStateChanged(COMPACT, width < TWO_COLUMN_WIDTH);
        root.pseudoClassStateChanged(DENSE_GRID, width >= TWO_COLUMN_WIDTH && width < COMFORTABLE_GRID_WIDTH);
    }

    private static void arrangeCards(GridPane cards, double width) {
        int columns = width < TWO_COLUMN_WIDTH ? 1 : 2;
        if (cards.getColumnConstraints().size() == columns) {
            return;
        }

        cards.getColumnConstraints().clear();
        for (int column = 0; column < columns; column++) {
            ColumnConstraints constraint = new ColumnConstraints();
            constraint.setPercentWidth(100.0 / columns);
            cards.getColumnConstraints().add(constraint);
        }
        for (int index = 0; index < cards.getChildren().size(); index++) {
            var card = cards.getChildren().get(index);
            GridPane.setConstraints(card, index % columns, index / columns);
            GridPane.setVgrow(card, Priority.ALWAYS);
        }
    }
}
