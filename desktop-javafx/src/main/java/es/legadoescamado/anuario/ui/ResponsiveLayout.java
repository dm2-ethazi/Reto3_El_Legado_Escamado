package es.legadoescamado.anuario.ui;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleExpression;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.Locale;

/** Layout rules in JavaFX logical units. The stylesheet owns the visual dimensions. */
public final class ResponsiveLayout {
    public static final double CAPTION_HEIGHT = 38;
    private static final double MIN_CONTENT_WIDTH = 640;
    private static final double MIN_CONTENT_HEIGHT = 480;
    private static final double START_CONTENT_WIDTH = 1060;
    private static final double START_CONTENT_HEIGHT = 740;
    private static final double SCREEN_FRACTION = 0.90;
    private static final double BASE_FONT_SIZE = 14;
    private static final double MIN_SCALE = 0.93;
    private static final double MAX_SCALE = 1.34;
    private static final double SCALE_RESPONSE = 0.35;
    private static final Object SCENE_SCALE = new Object();

    private static final double MIN_SIDEBAR_WIDTH = 211;
    private static final double MAX_SIDEBAR_WIDTH = 330;
    private static final double SIDEBAR_FRACTION = 0.267;
    // Two usable cards, a gutter between them, and space on both sides.
    private static final double TWO_COLUMN_WIDTH = 520;
    static final double PERSONAL_COLUMNS_WIDTH = 560;
    static final double TABLE_COLUMNS_GROWTH_WIDTH = 500;
    private static final double COMFORTABLE_GRID_WIDTH = 680;
    // The taller navigation rows leave room for the full sidebar logo at this height.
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

    private ResponsiveLayout() {
    }

    public static void configureWindow(Stage stage, Parent root, double captionHeight) {
        var available = Screen.getPrimary().getVisualBounds();
        double width = Math.min(START_CONTENT_WIDTH, available.getWidth() * SCREEN_FRACTION);
        double height = Math.min(START_CONTENT_HEIGHT + captionHeight, available.getHeight() * SCREEN_FRACTION);
        var scene = new Scene(root, width, height);
        configureScene(scene);
        stage.setScene(scene);
        stage.setOnShown(event -> {
            double horizontalChrome = stage.getWidth() - scene.getWidth();
            double verticalChrome = stage.getHeight() - scene.getHeight();
            stage.setMinWidth(Math.min(MIN_CONTENT_WIDTH + horizontalChrome, available.getWidth()));
            stage.setMinHeight(Math.min(MIN_CONTENT_HEIGHT + captionHeight + verticalChrome, available.getHeight()));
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
        scene.getStylesheets().addAll(ResponsiveLayout.class.getResource("theme.css").toExternalForm(),
                ResponsiveLayout.class.getResource("scrollbars.css").toExternalForm());
    }

    /** Shares the owning scene's density with properties CSS cannot size, such as ImageView fit. */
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
