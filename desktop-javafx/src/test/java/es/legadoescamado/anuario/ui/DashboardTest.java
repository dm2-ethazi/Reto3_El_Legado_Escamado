package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.config.Texts;

import es.legadoescamado.anuario.AnuarioApp;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
import es.legadoescamado.anuario.characters.StudentFacts;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TableRow;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.image.WritableImage;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.stage.Screen;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "anuario.ui.test", matches = "true")
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class DashboardTest {
    @BeforeAll
    static void startJavaFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void stopJavaFx() {
        Platform.exit();
    }

    @Test
    void keyboardNavigationKeepsKeyTipsAndActionsInTheirActiveContext(@org.junit.jupiter.api.io.TempDir Path dir)
            throws Exception {
        String oldDemo = System.setProperty("anuario.students.demo", "true");
        String oldStore = System.setProperty("anuario.students.store", dir.resolve("personajes.json").toString());
        String oldSettings = System.setProperty("anuario.api.settings", dir.resolve("api.txt").toString());
        String oldUrl = System.setProperty("anuario.api.base-url", "http://127.0.0.1:1");
        String oldMap = System.setProperty("anuario.map.online", "false");
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var stage = new Stage();
                app.start(stage);
                return stage;
            });
            var stage = window;
            var scene = stage.getScene();
            await(stage::isFocused);
            System.out.printf(java.util.Locale.ROOT, "Escala de salida JavaFX %.2f × %.2f%n",
                    runOnFxThread(stage::getOutputScaleX), runOnFxThread(stage::getOutputScaleY));
            runOnFxThread(() -> {
                scene.lookup("#home-nav").requestFocus();
                key(scene, KeyCode.TAB, false, false);
                assertSame(scene.lookup("#students-nav"), scene.getFocusOwner());
                key(scene, KeyCode.TAB, false, true);
                assertSame(scene.lookup("#home-nav"), scene.getFocusOwner());
                key(scene, KeyCode.ALT, false, false);
                assertTrue(keyTipCodes(scene).containsAll(List.of("I", "P", "R", "S", "C", "M", "A")));
                assertTrue(scene.lookup("#keyTips").isMouseTransparent());
                saveSnapshot(scene, "atajos-inicio.png");
                key(scene, KeyCode.ALT, false, false);
                assertNull(scene.lookup("#keyTips"));
                Node root = scene.getRoot();
                root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ALT, false, false, true, false));
                root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, true, false));
                root.fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", KeyCode.ALT, false, false, false, false));
                assertNull(scene.lookup("#keyTips"));
                key(scene, KeyCode.ALT, false, false);
                key(scene, KeyCode.Z, false, false);
                assertTrue(keyTipCodes(scene).contains("P"));
                key(scene, KeyCode.P, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).containsAll(List.of("BU", "NU", "TB")),
                    () -> "Indicadores de Comunidad educativa: " + keyTipCodes(scene));
            runOnFxThread(() -> {
                stage.setWidth(1000);
                stage.setHeight(720);
                return null;
            });
            await(() -> Math.abs(scene.getWidth() - 1000) <= 1 && keyTipCodes(scene).contains("BU"));
            runOnFxThread(() -> {
                assertDistinctTipPositions(scene);
                saveSnapshot(scene, "atajos-personajes-compacto.png");
                key(scene, KeyCode.B, false, false);
                key(scene, KeyCode.U, false, false);
                assertNull(scene.lookup("#keyTips"));
                var search = (TextField) scene.lookup("#search");
                assertSame(search, scene.getFocusOwner());
                search.setText("Inés Tejeda");
                return null;
            });
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                var search = (TextField) scene.lookup("#search");
                key(scene, KeyCode.ALT, false, false);
                key(scene, KeyCode.A, true, false);
                assertNull(scene.lookup("#keyTips"));
                assertEquals(search.getText(), search.getSelectedText());
                search.positionCaret(0);
                key(scene, KeyCode.DELETE, false, false);
                assertNull(scene.lookup("#confirmationOverlay"));
                assertEquals("nés Tejeda", search.getText());
                search.setText("Inés Tejeda");
                key(scene, KeyCode.N, true, false);
                assertTrue(scene.lookup("#studentForm").isVisible());
                key(scene, KeyCode.ALT, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).containsAll(List.of("GU", "QC", "FD")),
                    () -> "Indicadores del formulario: " + keyTipCodes(scene));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-formulario.png");
                key(scene, KeyCode.ESCAPE, false, false);
                assertNull(scene.lookup("#keyTips"));
                key(scene, KeyCode.S, true, false);
                assertTrue(textOf(scene, "#studentFormError").contains("Indica el nombre"));
                var birth = (DatePicker) scene.lookup("#confirmedBirthDate");
                birth.show();
                key(scene, KeyCode.ESCAPE, false, false);
                assertTrue(scene.lookup("#studentForm").isVisible());
                birth.hide();
                var house = (ComboBox<?>) scene.lookup("#studentHouse");
                house.show();
                key(scene, KeyCode.S, true, false);
                assertTrue(scene.lookup("#studentForm").isVisible());
                house.hide();
                key(scene, KeyCode.ESCAPE, false, false);
                assertNull(scene.lookup("#studentForm"));
                key(scene, KeyCode.F5, false, false);
                return null;
            });
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                key(scene, KeyCode.F, true, false);
                assertSame(scene.lookup("#search"), scene.getFocusOwner());
                var table = (TableView<?>) scene.lookup("#table");
                table.getSelectionModel().selectFirst();
                table.requestFocus();
                key(scene, KeyCode.DELETE, false, false);
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                assertSame(scene.lookup("#cancelConfirmation"), scene.getFocusOwner());
                key(scene, KeyCode.ESCAPE, false, false);
                assertNull(scene.lookup("#confirmationOverlay"));
                key(scene, KeyCode.E, true, false);
                assertTrue(scene.lookup("#studentForm").isVisible());
                key(scene, KeyCode.ESCAPE, false, false);
                key(scene, KeyCode.ENTER, false, false);
                return null;
            });
            await(() -> scene.lookup("#detailTabs").isVisible());
            runOnFxThread(() -> {
                key(scene, KeyCode.ALT, false, false);
                assertTrue(keyTipCodes(scene).containsAll(List.of("TP", "TX", "TM", "TU")), keyTipCodes(scene).toString());
                key(scene, KeyCode.T, false, false);
                key(scene, KeyCode.X, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).contains("XD"));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-magia.png");
                key(scene, KeyCode.T, false, false);
                key(scene, KeyCode.U, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).contains("UA"));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-gps.png");
                key(scene, KeyCode.T, false, false);
                key(scene, KeyCode.M, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).containsAll(List.of("WF", "WI")),
                    () -> "Indicadores de Multimedia: " + keyTipCodes(scene));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-multimedia.png");
                scene.getRoot().fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                        false, false, false, false, true, false, false, false, false, true, null));
                assertNull(scene.lookup("#keyTips"));
                key(scene, KeyCode.P, true, false);
                assertTrue(scene.lookup("#reports").isVisible());
                key(scene, KeyCode.ALT, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).containsAll(List.of("YL", "YI", "GI")),
                    () -> "Indicadores de Informes PDF: " + keyTipCodes(scene));
            runOnFxThread(() -> {
                key(scene, KeyCode.Y, false, false);
                key(scene, KeyCode.L, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).contains("GB"));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-informes.png");
                key(scene, KeyCode.S, false, false);
                return null;
            });
            await(() -> scene.lookup("#updateYearbook") != null && keyTipCodes(scene).contains("HC"));
            assertFalse(runOnFxThread(() -> keyTipCodes(scene).contains("HS")));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-sincronizacion.png");
                key(scene, KeyCode.C, false, false);
                return null;
            });
            await(() -> keyTipCodes(scene).contains("HG"));
            runOnFxThread(() -> {
                saveSnapshot(scene, "atajos-configuracion.png");
                key(scene, KeyCode.ESCAPE, false, false);
                key(scene, KeyCode.F1, false, false);
                scene.getRoot().applyCss();
                assertEquals(6, scene.lookup("#confirmationOverlay").lookupAll(".keyboard-help-heading").size());
                saveSnapshot(scene, "atajos-ayuda.png");
                key(scene, KeyCode.ESCAPE, false, false);
                assertNull(scene.lookup("#confirmationOverlay"));
                key(scene, KeyCode.F11, false, false);
                return null;
            });
            await(stage::isFullScreen);
            runOnFxThread(() -> { key(scene, KeyCode.ESCAPE, false, false); return null; });
            await(() -> !stage.isFullScreen());
        } finally {
            var stage = window;
            runOnFxThread(() -> { app.stop(); if (stage != null) stage.close(); return null; });
            restoreProperty("anuario.students.demo", oldDemo);
            restoreProperty("anuario.students.store", oldStore);
            restoreProperty("anuario.api.settings", oldSettings);
            restoreProperty("anuario.api.base-url", oldUrl);
            restoreProperty("anuario.map.online", oldMap);
        }
    }

    private static void key(Scene scene, KeyCode code, boolean control, boolean shift) {
        for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            Node target = scene.getFocusOwner() == null ? scene.getRoot() : scene.getFocusOwner();
            target.fireEvent(new KeyEvent(type, "", "", code, shift, control,
                    code == KeyCode.ALT && type == KeyEvent.KEY_PRESSED, false));
        }
    }

    private static List<String> keyTipCodes(Scene scene) {
        Node layer = scene.lookup("#keyTips");
        return layer == null ? List.of() : layer.lookupAll(".key-tip").stream().filter(Node::isVisible)
                .map(Label.class::cast).map(Label::getText).toList();
    }

    private static void assertDistinctTipPositions(Scene scene) {
        var badges = scene.lookup("#keyTips").lookupAll(".key-tip").stream().filter(Node::isVisible).toList();
        for (int i = 0; i < badges.size(); i++) {
            var bounds = badges.get(i).localToScene(badges.get(i).getLayoutBounds());
            assertTrue(bounds.getMinX() >= 0 && bounds.getMinY() >= 0
                    && bounds.getMaxX() <= scene.getWidth() && bounds.getMaxY() <= scene.getHeight());
            for (int j = i + 1; j < badges.size(); j++) {
                assertFalse(bounds.intersects(badges.get(j).localToScene(badges.get(j).getLayoutBounds())));
            }
        }
    }

    @Test
    void accessibilityAssociatesFormLabelsAndExposesValidationHelp() throws Exception {
        runOnFxThread(() -> {
            var writes = new AtomicInteger();
            var form = new StudentForm(null, true, (editor, saved) -> writes.incrementAndGet(),
                    id -> java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty()), () -> {});
            var stage = new Stage();
            var scene = new Scene(new ConfirmationDialog(form), 1060, 740);
            ResponsiveLayout.configureScene(scene);
            stage.setScene(scene);
            stage.show();
            try {
                var name = (TextField) scene.lookup("#studentName");
                assertTrue(name.getAccessibleHelp().contains("160"));
                assertTrue(form.lookupAll(".member-field-label").stream().map(Label.class::cast)
                        .anyMatch(label -> label.getLabelFor() == name));
                for (String id : List.of("#studentHouse", "#memberRole", "#memberSpecies", "#studentGender",
                        "#confirmedBirthDate", "#nationalityOptions", "#studentDescription")) {
                    Node field = scene.lookup(id);
                    assertTrue(field != null && field.getAccessibleHelp() != null && !field.getAccessibleHelp().isBlank(), id);
                    assertTrue(form.lookupAll(".member-field-label").stream().map(Label.class::cast)
                            .anyMatch(label -> label.getLabelFor() == field), id);
                }
                fire(scene, "#saveStudent");
                assertEquals(0, writes.get());
                assertTrue(name.getAccessibleHelp().startsWith("Error:"));
                assertSame(name, scene.getFocusOwner());
                name.setText("Miembro de prueba");
                assertFalse(name.getAccessibleHelp().startsWith("Error:"));
                var loader = new FXMLLoader(getClass().getResource("fxml/reports.fxml"), Texts.bundle());
                Parent reports = loader.load();
                for (String id : List.of("listingName", "houseFilter", "roleFilter", "speciesFilter", "personName", "personResults")) {
                    Node field = (Node) loader.getNamespace().get(id);
                    Label label = (Label) loader.getNamespace().get(id + "Label");
                    assertSame(field, label.getLabelFor(), id);
                    assertFalse(field.getAccessibleHelp().isBlank(), id);
                }
                var gps = new TextField();
                var gpsError = new Label("Latitud fuera de rango");
                gpsError.setVisible(false);
                AccessibilitySupport.fieldError(gps, gpsError, "Latitud entre -90 y 90 grados.");
                assertFalse(gps.getAccessibleHelp().startsWith("Error:"));
                gpsError.setVisible(true);
                assertTrue(gps.getAccessibleHelp().contains("Latitud fuera de rango"));
                gpsError.setVisible(false);
                assertFalse(gps.getAccessibleHelp().startsWith("Error:"));
            } finally { stage.close(); }
            return null;
        });
    }

    @Test
    void birthDateAllowsPastAndTodayAndRejectsFutureInBothForms() throws Exception {
        var original = new CharacterProfile(UUID.randomUUID(), "Miembro de prueba", CharacterProfile.House.GRYFFINDOR,
                "Profesor", null, "Agosto de 1881", null, null, null, null, null, null, null, List.of(), null, List.of());
        var today = LocalDate.now();
        var past = today.minusMonths(1).withDayOfMonth(10);
        var future = today.plusDays(1);
        for (boolean editing : List.of(false, true)) {
            runOnFxThread(() -> {
                var writes = new AtomicInteger();
                var form = new StudentForm(editing ? original : null, true, (editor, saved) -> writes.incrementAndGet(),
                        id -> java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty()), () -> {});
                var stage = new Stage();
                var scene = new Scene(new ConfirmationDialog(form), 1060, 740);
                ResponsiveLayout.configureScene(scene);
                stage.setScene(scene);
                stage.show();
                try {
                    if (!editing) {
                        ((TextField) scene.lookup("#studentName")).setText("Miembro de prueba");
                        select(scene, "#studentHouse", CharacterProfile.House.GRYFFINDOR);
                        select(scene, "#memberRole", MemberEligibility.Role.TEACHER);
                    } else {
                        assertTrue(form.lookupAll(".student-source-suggestion").stream().map(Label.class::cast)
                                .anyMatch(label -> label.getText().contains("Agosto de 1881")));
                    }
                    var birth = (DatePicker) scene.lookup("#confirmedBirthDate");
                    birth.show();
                    var tomorrow = birthDayCell(future);
                    assertTrue(tomorrow.isDisabled());
                    assertEquals(Color.GRAY, tomorrow.getTextFill());
                    assertFalse(birthDayCell(today).isDisabled());
                    clickBirthDay(today);
                    assertEquals(today, birth.getValue());
                    assertEquals(StudentFacts.DATE.format(today), birth.getEditor().getText());

                    birth.setValue(past.plusDays(1));
                    birth.show();
                    assertFalse(birthDayCell(past).isDisabled());
                    clickBirthDay(past);
                    assertFalse(birth.isShowing());
                    assertEquals(past, birth.getValue());

                    for (var date : List.of(LocalDate.of(1681, 8, 15), today)) {
                        birth.getEditor().setText(StudentFacts.DATE.format(date));
                        dispatchKey(birth, KeyEvent.KEY_RELEASED, KeyCode.ENTER);
                        assertEquals(date, birth.getValue());
                    }
                    birth.getEditor().setText(StudentFacts.DATE.format(future));
                    dispatchKey(birth, KeyEvent.KEY_RELEASED, KeyCode.ENTER);
                    assertEquals(today, birth.getValue());
                    assertBirthDateNotice(scene);
                    fire(scene, "#confirmOperation");
                    assertEquals(StudentFacts.DATE.format(future), birth.getEditor().getText());

                    birth.getEditor().setText(StudentFacts.DATE.format(future.plusDays(1)));
                    birth.commitValue();
                    assertEquals(today, birth.getValue());
                    fire(scene, "#saveStudent");
                    assertBirthDateNotice(scene);
                    assertEquals(0, writes.get());
                } finally {
                    ConfirmationDialog.dismiss(scene);
                    stage.close();
                }
                return null;
            });
        }
    }

    private static DateCell birthDayCell(LocalDate date) {
        return Window.getWindows().stream().filter(PopupWindow.class::isInstance)
                .filter(Window::isShowing).flatMap(window -> window.getScene().getRoot().lookupAll(".day-cell").stream())
                .filter(DateCell.class::isInstance).map(DateCell.class::cast)
                .filter(cell -> date.equals(cell.getItem())).findFirst().orElseThrow();
    }

    private static void clickBirthDay(LocalDate date) {
        birthDayCell(date).fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, true, null));
    }

    private static void assertBirthDateNotice(Scene scene) {
        scene.getRoot().applyCss();
        assertTrue(scene.lookup("#confirmationOverlay").lookupAll(".label").stream().filter(Label.class::isInstance)
                .map(Label.class::cast).anyMatch(label ->
                        label.getText().equals("La fecha de nacimiento no puede ser posterior a la fecha actual")));
    }

    @Test
    void videoViewportDoesNotDependOnNativeMediaDimensions() throws Exception {
        runOnFxThread(() -> {
            var view = new javafx.scene.media.MediaView();
            var frame = StudentMediaController.videoViewport(view);
            assertFalse(view.isManaged());
            assertTrue(view.isPreserveRatio());
            assertEquals(0.0, frame.prefWidth(-1));
            assertEquals(0.0, frame.prefHeight(-1));
            frame.resize(640, 360);
            frame.layout();
            assertEquals(640.0, view.getFitWidth());
            assertEquals(360.0, view.getFitHeight());
            frame.resize(300, 500);
            frame.layout();
            assertEquals(300.0, view.getFitWidth());
            assertEquals(500.0, view.getFitHeight());
            assertEquals(300.0, ((javafx.scene.shape.Rectangle) frame.getClip()).getWidth());
            return null;
        });
    }

    @Test
    void shortVideoFinishesAndKeepsItsPlayerAcrossFullscreen(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path store = dir.resolve("personajes.json");
        Path clip = dir.resolve("video-prueba.mp4");
        try (var source = getClass().getResourceAsStream("/demo/media/Prueba de color.mp4")) {
            java.nio.file.Files.copy(source, clip);
        }
        var repo = new es.legadoescamado.anuario.characters.MockCharacterRepository(store);
        var member = repo.searchMembers(new CharacterRepository.Query("Inés Tejeda", null, null, 0, 10, List.of()))
                .toCompletableFuture().get(5, TimeUnit.SECONDS).items().getFirst();
        repo.importMedia(member.id(), es.legadoescamado.anuario.characters.MediaRepository.Kind.VIDEO,
                List.of(clip), 4_000L).toCompletableFuture().get(5, TimeUnit.SECONDS);
        String oldDemo = System.setProperty("anuario.students.demo", "true");
        String oldStore = System.setProperty("anuario.students.store", store.toString());
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var stage = new Stage();
                app.start(stage);
                stage.toFront();
                stage.requestFocus();
                return stage;
            });
            var stage = window;
            var scene = stage.getScene();
            await(stage::isFocused);
            runOnFxThread(() -> { dispatchKey(scene.getRoot(), KeyEvent.KEY_RELEASED, KeyCode.F11); return null; });
            await(stage::isFullScreen);
            runOnFxThread(() -> { dispatchKey(scene.getRoot(), KeyEvent.KEY_RELEASED, KeyCode.F11); return null; });
            await(() -> !stage.isFullScreen());

            runOnFxThread(() -> {
                ((ToggleButton) scene.lookup("#media-nav")).fire();
                ((TextField) scene.lookup("#search")).setText("Inés Tejeda");
                return null;
            });
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                table.getSelectionModel().selectFirst();
                table.requestFocus();
                dispatchKey(table, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                return null;
            });
            await(() -> scene.lookup("#videoGallery") != null);
            runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var videos = (javafx.scene.layout.TilePane) scene.lookup("#videoGallery");
                Node shortClip = videos.getChildren().stream().filter(card -> card.lookupAll(".label").stream()
                        .anyMatch(node -> ((Label) node).getText().equals("video-prueba.mp4"))).findFirst().orElseThrow();
                shortClip.lookupAll(".button").stream().map(Button.class::cast)
                        .filter(button -> button.getText().equals("Reproducir")).findFirst().orElseThrow().fire();
                return null;
            });
            await(() -> scene.lookup("#playVideo") instanceof Button button && !button.isDisabled(),
                    () -> textOf(scene, "#videoStatus"));
            var view = runOnFxThread(() -> (MediaView) ((javafx.scene.layout.StackPane) scene.lookup("#videoViewport"))
                    .getChildren().getFirst());
            var playback = runOnFxThread(view::getMediaPlayer);
            var seek = runOnFxThread(() -> (Slider) scene.lookup("#mediaSeek"));
            var volume = runOnFxThread(() -> (Slider) scene.lookup("#mediaVolume"));
            var before = runOnFxThread(() -> {
                volume.setValue(0.35);
                assertEquals(4, scene.getRoot().lookupAll(".video-icon-button").size());
                var frame = scene.lookup("#videoViewport").getLayoutBounds();
                ((Button) scene.lookup("#playVideo")).requestFocus();
                key(scene, KeyCode.SPACE, false, false);
                return frame;
            });
            await(() -> playback.getCurrentTime().greaterThan(Duration.millis(450)));
            runOnFxThread(() -> {
                assertEquals(before, scene.lookup("#videoViewport").getLayoutBounds());
                assertVideoAspectRatio(view);
                key(scene, KeyCode.SPACE, false, false);
                return null;
            });
            await(() -> playback.getStatus() == MediaPlayer.Status.PAUSED);

            runOnFxThread(() -> {
                key(scene, KeyCode.UP, false, false);
                assertEquals(0.40, volume.getValue(), 0.001);
                key(scene, KeyCode.DOWN, false, false);
                assertEquals(0.35, volume.getValue(), 0.001);
                key(scene, KeyCode.M, false, false);
                assertTrue(playback.isMute());
                key(scene, KeyCode.M, false, false);
                assertFalse(playback.isMute());
                key(scene, KeyCode.RIGHT, false, false);
                assertEquals(seek.getMax(), seek.getValue());
                return null;
            });
            await(() -> playback.getCurrentTime().toMillis() >= seek.getMax() - 150);
            runOnFxThread(() -> {
                key(scene, KeyCode.LEFT, false, false);
                assertEquals(0, seek.getValue());
                return null;
            });
            await(() -> playback.getCurrentTime().lessThan(Duration.millis(150)));
            runOnFxThread(() -> {
                key(scene, KeyCode.END, false, false);
                assertEquals(seek.getMax(), seek.getValue());
                return null;
            });
            await(() -> playback.getCurrentTime().toMillis() >= seek.getMax() - 150);
            runOnFxThread(() -> {
                key(scene, KeyCode.HOME, false, false);
                assertEquals(0, seek.getValue());
                return null;
            });
            await(() -> playback.getCurrentTime().lessThan(Duration.millis(150)));
            var pausedAt = runOnFxThread(playback::getCurrentTime);
            runOnFxThread(() -> { key(scene, KeyCode.F, false, false); return null; });
            await(() -> stage.isFullScreen() && scene.getHeight() >= Screen.getPrimary().getBounds().getHeight() - 2);
            runOnFxThread(() -> {
                assertSame(playback, view.getMediaPlayer());
                assertEquals(pausedAt, playback.getCurrentTime());
                assertEquals(0.35, playback.getVolume(), 0.001);
                assertEquals("Salir de pantalla completa", scene.lookup("#fullscreenVideo").getAccessibleText());
                assertVideoAspectRatio(view);
                key(scene, KeyCode.ALT, false, false);
                assertTrue(keyTipCodes(scene).containsAll(List.of("VR", "VF", "VU")));
                saveSnapshot(scene, "reproductor-pantalla-completa.png");
                key(scene, KeyCode.F1, false, false);
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                key(scene, KeyCode.ESCAPE, false, false);
                assertTrue(stage.isFullScreen());
                dispatchKey(scene.getRoot(), KeyEvent.KEY_PRESSED, KeyCode.ESCAPE);
                return null;
            });
            await(() -> !stage.isFullScreen() && scene.lookup("#videoPresentation") == null);
            runOnFxThread(() -> {
                assertSame(playback, view.getMediaPlayer());
                assertEquals(pausedAt, playback.getCurrentTime());
                var frame = scene.lookup("#videoViewport");
                frame.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY, 2,
                        false, false, false, false, false, false, false, false, false, true, null));
                return null;
            });
            await(() -> stage.isFullScreen() && scene.lookup("#videoPresentation") != null);
            runOnFxThread(() -> { fire(scene, "#fullscreenVideo"); return null; });
            await(() -> !stage.isFullScreen() && scene.lookup("#videoPresentation") == null);
            runOnFxThread(() -> {
                assertSame(playback, view.getMediaPlayer());
                assertEquals(pausedAt, playback.getCurrentTime());
                fire(scene, "#playVideo");
                return null;
            });
            await(() -> playback.getCurrentTime().greaterThan(pausedAt.add(Duration.millis(200))));
            assertVideoFinished(scene, seek, playback);
            runOnFxThread(() -> { saveSnapshot(scene, "reproductor-finalizado.png"); return null; });

            runOnFxThread(() -> {
                fire(scene, "#playVideo");
                assertEquals(0, seek.getValue());
                assertSame(playback, view.getMediaPlayer());
                assertEquals(0.35, playback.getVolume(), 0.001);
                return null;
            });
            await(() -> playback.getStatus() == MediaPlayer.Status.PLAYING
                    && playback.getCurrentTime().greaterThan(Duration.millis(450))
                    && playback.getCurrentTime().lessThan(Duration.millis(1500)),
                    () -> "Repetición: " + playback.getStatus() + ", reloj " + playback.getCurrentTime());
            runOnFxThread(() -> { fire(scene, "#restartVideo"); assertEquals(0, seek.getValue()); return null; });
            await(() -> playback.getStatus() == MediaPlayer.Status.PLAYING && seek.getValue() < 450);
            assertVideoFinished(scene, seek, playback);

            runOnFxThread(() -> {
                seek.setValue(seek.getMax() / 2);
                seek.fireEvent(new MouseEvent(MouseEvent.MOUSE_RELEASED, 1, 1, 1, 1, MouseButton.PRIMARY, 1,
                        false, false, false, false, false, false, false, false, false, true, null));
                return null;
            });
            await(() -> playback.getStatus() == MediaPlayer.Status.PAUSED && playback.getCurrentTime().toMillis() > seek.getMax() * 0.35
                    && playback.getCurrentTime().toMillis() < seek.getMax() * 0.65,
                    () -> "Búsqueda tras finalizar: " + playback.getStatus() + ", reloj " + playback.getCurrentTime());
            runOnFxThread(() -> { fire(scene, "#playVideo"); return null; });
            assertVideoFinished(scene, seek, playback);
            runOnFxThread(() -> { fire(scene, "#restartVideo"); assertEquals(0, seek.getValue()); return null; });
            await(() -> playback.getStatus() == MediaPlayer.Status.PAUSED && playback.getCurrentTime().lessThan(Duration.millis(150)),
                    () -> "Reinicio tras finalizar: " + playback.getStatus() + ", reloj " + playback.getCurrentTime());
        } finally {
            Stage stage = window;
            runOnFxThread(() -> {
                app.stop();
                if (stage != null) stage.close();
                return null;
            });
            restoreProperty("anuario.students.store", oldStore);
            restoreProperty("anuario.students.demo", oldDemo);
        }
    }

    private void assertVideoFinished(Scene scene, Slider seek, MediaPlayer playback) throws Exception {
        await(() -> seek.getValue() == seek.getMax()
                        && "Reproducir".equals(scene.lookup("#playVideo").getAccessibleText()),
                () -> "Fin del vídeo: " + playback.getStatus() + ", reloj " + playback.getCurrentTime()
                        + ", indicador " + seek.getValue() + " / " + seek.getMax());
        runOnFxThread(() -> {
            var times = scene.lookup(".video-timeline").lookupAll(".video-time").stream()
                    .map(node -> ((Label) node).getText()).toList();
            assertEquals(List.of("0:04", "0:04"), times);
            assertEquals(playback.getTotalDuration().toMillis(), seek.getValue());
            assertEquals("Reproducir", scene.lookup("#playVideo").getAccessibleText());
            return null;
        });
    }

    private static void assertVideoAspectRatio(MediaView view) {
        var video = view.getMediaPlayer().getMedia();
        var bounds = view.getLayoutBounds();
        assertEquals((double) video.getWidth() / video.getHeight(), bounds.getWidth() / bounds.getHeight(), 0.01);
        assertTrue(bounds.getWidth() <= view.getFitWidth() + 1);
        assertTrue(bounds.getHeight() <= view.getFitHeight() + 1);
    }

    private static void dispatchKey(Node target, javafx.event.EventType<KeyEvent> type, KeyCode key) {
        target.fireEvent(new KeyEvent(type, "", "", key, false, false, false, false));
    }

    @Test
    void oversizedVideoShowsAcknowledgementWithoutStartingAnUpload(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var repo = new es.legadoescamado.anuario.characters.MockCharacterRepository(dir.resolve("personajes.json"));
        var member = repo.searchMembers(new CharacterRepository.Query("Harry Potter", null, null, 0, 10, List.of()))
                .toCompletableFuture().get(5, TimeUnit.SECONDS).items().getFirst();
        var original = repo.findMedia(member.id()).toCompletableFuture().get(5, TimeUnit.SECONDS);
        Path large = dir.resolve("demasiado-grande.mp4");
        try (var file = new java.io.RandomAccessFile(large.toFile(), "rw")) {
            file.setLength(es.legadoescamado.anuario.characters.MediaRepository.VIDEO_LIMIT + 1);
        }
        var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/student-media.fxml"), Texts.bundle());
        var writes = new AtomicInteger();
        Stage stage = runOnFxThread(() -> {
            var scene = new Scene(new ConfirmationDialog(loader.load()), 1000, 720);
            ResponsiveLayout.configureScene(scene);
            var window = new Stage();
            window.setScene(scene);
            window.show();
            var controller = loader.<StudentMediaController>getController();
            controller.configure(repo, saved -> writes.incrementAndGet());
            controller.showMember(member);
            controller.setActive(true);
            return window;
        });
        try {
            var scene = stage.getScene();
            await(() -> scene.lookup("#addVideo") != null);
            runOnFxThread(() -> {
                loader.<StudentMediaController>getController().importSelection(
                        es.legadoescamado.anuario.characters.MediaRepository.Kind.VIDEO, List.of(large));
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var overlay = scene.lookup("#confirmationOverlay");
                assertTrue(overlay.isVisible());
                String message = overlay.lookupAll(".label").stream().map(Label.class::cast)
                        .map(Label::getText).filter(label -> label.contains("50 MiB")).findFirst().orElseThrow();
                assertTrue(message.contains("demasiado-grande.mp4"));
                assertTrue(message.contains("52.428.801 bytes"));
                assertTrue(message.contains("No se ha enviado"));
                assertEquals("Aceptar", ((Button) scene.lookup("#confirmOperation")).getText());
                fire(scene, "#confirmOperation");
                assertNull(scene.lookup("#confirmationOverlay"));
                return null;
            });
            assertEquals(0, writes.get());
            assertEquals(original, repo.findMedia(member.id()).toCompletableFuture().get(5, TimeUnit.SECONDS));
        } finally {
            runOnFxThread(() -> { loader.<StudentMediaController>getController().setActive(false); stage.close(); return null; });
        }
    }

    @Test
    void locationMapKeepsThePinWhileBrowsingAndResizing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        var app = new AnuarioApp();
        var opened = new java.util.concurrent.atomic.AtomicReference<String>();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            String demo = System.setProperty("anuario.students.demo", "true");
            String store = System.setProperty("anuario.students.store", dir.resolve("members.json").toString());
            try {
                app.start(stage);
                StudentLocationController.configureBrowser(stage.getScene(), opened::set);
                ((ToggleButton) stage.getScene().lookup("#students-nav")).fire();
                ((TextField) stage.getScene().lookup("#search")).setText("Harry Potter");
            } finally {
                restoreProperty("anuario.students.demo", demo);
                restoreProperty("anuario.students.store", store);
            }
            return stage;
        });
        var scene = window.getScene();
        String oldGooglePage = System.setProperty("anuario.map.google.page", "");
        String oldMapAvailability = System.getProperty("anuario.map.online");
        try {
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> { selectTableDetail(scene, 0); return null; });
            await(() -> detailShows(scene, "Harry Potter"));
            runOnFxThread(() -> { selectLocationTab(scene); return null; });
            await(() -> scene.lookup("#locationMap") instanceof LocationMap map && map.getWidth() > 0);
            awaitCartography(scene);
            var view = runOnFxThread(() -> {
                var map = (LocationMap) scene.lookup("#locationMap");
                assertTrue(detailText(scene, "OpenStreetMap"));
                assertTrue(scene.lookup("#locationAttribution").isVisible());
                fire(scene, "#openLocation");
                assertEquals("https://www.google.com/maps/search/?api=1&query=51.508120%2C-0.128440", opened.get());
                assertNull(scene.lookup("#openGoogleEmbed"));
                fire(scene, "#openGoogleSatellite");
                assertEquals("https://www.google.com/maps/@?api=1&map_action=map&center=51.508120%2C-0.128440&basemap=satellite&zoom=15",
                        opened.get());
                var center = map.markerPosition();
                sendMapKey(map, KeyEvent.KEY_PRESSED, KeyCode.RIGHT);
                double displacement = center.getX() - map.markerPosition().getX();
                assertEquals(64, displacement, 0.1);
                javafx.event.Event.fireEvent(map, new ScrollEvent(ScrollEvent.SCROLL, 100, 100, 100, 100,
                        false, false, false, false, false, false, 0, 40, 0, 40,
                        ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
                assertEquals(displacement * 2, center.getX() - map.markerPosition().getX(), 0.1);
                fire(scene, "#centerLocation");
                assertEquals(center.getX(), map.markerPosition().getX(), 0.1);
                assertEquals(center.getY(), map.markerPosition().getY(), 0.1);
                fire(scene, "#zoomOutLocation");
                fire(scene, "#expandLocationMap");
                assertNotEquals(scene, map.getScene());
                return map;
            });
            try {
                await(() -> view.getWidth() > 750);
                awaitCartography(runOnFxThread(view::getScene));
                runOnFxThread(() -> {
                    var expanded = view.getScene();
                    saveSnapshot(expanded, "ubicacion-mapa-ampliado.png");
                    fire(expanded, "#expandLocationMap");
                    assertSame(view, scene.lookup("#locationMap"));
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    if (view.getScene() != null && view.getScene() != scene) ((Stage) view.getScene().getWindow()).close();
                    return null;
                });
            }

            runOnFxThread(() -> {
                window.setWidth(1000);
                window.setHeight(720);
                return null;
            });
            await(() -> Math.abs(scene.getWidth() - 1000) < 2 && Math.abs(scene.getHeight() - 720) < 2);
            awaitCartography(scene);
            runOnFxThread(() -> {
                assertTrue(view.getWidth() > 500 && view.getHeight() > 150);
                assertEquals(51.508120, Double.parseDouble(((Label) scene.lookup("#locationLatitude")).getText().split(" ")[1]), 0.000001);
                saveSnapshot(scene, "ubicacion-1000x720.png");
                window.setMaximized(true);
                return null;
            });
            await(window::isMaximized);
            awaitCartography(scene);
            runOnFxThread(() -> { saveSnapshot(scene, "ubicacion-maximizada.png"); window.setMaximized(false); return null; });
            await(() -> !window.isMaximized());
            runOnFxThread(() -> { sendMapKey(scene.getRoot(), KeyEvent.KEY_RELEASED, KeyCode.F11); return null; });
            await(window::isFullScreen);
            awaitCartography(scene);
            runOnFxThread(() -> {
                saveSnapshot(scene, "ubicacion-f11.png");
                sendMapKey(scene.getRoot(), KeyEvent.KEY_RELEASED, KeyCode.F11);
                return null;
            });
            await(() -> !window.isFullScreen());

            runOnFxThread(() -> {
                System.setProperty("anuario.map.online", "false");
                fire(scene, "#centerLocation");
                assertTrue(detailText(scene, "Mapa no disponible"));
                fire(scene, "#openLocation");
                assertEquals("https://www.google.com/maps/search/?api=1&query=51.508120%2C-0.128440", opened.get());
                restoreProperty("anuario.map.online", oldMapAvailability);
                fire(scene, "#editLocation");
                assertEquals("-0.128440", ((TextField) scene.lookup("#locationLon")).getText());
                System.setProperty("anuario.map.google.page", "https://maps.example.org/dein/google-maps.html");
                fire(scene, "#cancelLocation");
                assertTrue(detailText(scene, "-0.128440"));
                fire(scene, "#openGoogleEmbed");
                assertEquals("https://maps.example.org/dein/google-maps.html#coordinates=51.508120%2C-0.128440", opened.get());
                fire(scene, "#back");
                ((TextField) scene.lookup("#search")).setText("Hermione Granger");
                return null;
            });
            await(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                return table.getItems().size() == 1 && ((CharacterProfile) table.getItems().getFirst()).nombre().equals("Hermione Granger");
            });
            runOnFxThread(() -> { selectTableDetail(scene, 0); return null; });
            await(() -> detailShows(scene, "Hermione Granger"));
            runOnFxThread(() -> { selectLocationTab(scene); return null; });
            await(() -> scene.lookup("#locationEmpty") != null);
            runOnFxThread(() -> {
                assertNull(scene.lookup("#locationMap"));
                assertNull(scene.lookup("#openLocation"));
                return null;
            });
        } finally {
            restoreProperty("anuario.map.google.page", oldGooglePage);
            restoreProperty("anuario.map.online", oldMapAvailability);
            runOnFxThread(() -> { window.close(); app.stop(); return null; });
        }
    }

    private void awaitCartography(Scene scene) throws Exception {
        if (Boolean.getBoolean("anuario.map.online")) {
            await(() -> scene.lookup(".location-map-status") instanceof Label label
                    && (!label.isVisible() || !label.getText().startsWith("Cargando")));
        }
    }

    private static void selectLocationTab(Scene scene) {
        var tabs = (TabPane) scene.lookup("#detailTabs");
        tabs.getSelectionModel().select(tabs.getTabs().stream().filter(tab -> tab.getText().equals("Ubicación"))
                .findFirst().orElseThrow());
    }

    private static void sendMapKey(Node target, javafx.event.EventType<KeyEvent> type, KeyCode code) {
        javafx.event.Event.fireEvent(target, new KeyEvent(type, "", "", code, false, false, false, false));
    }

    @Test
    void filtersSpeciesWithTheCatalogAndPreservesTheOtherFilters() throws Exception {
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var timeoutOnce = new java.util.concurrent.atomic.AtomicBoolean(true);
        var releaseTimeout = new java.util.concurrent.CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(executor);
            server.createContext("/api/v1/personajes", exchange -> {
                try (exchange) {
                    if (!exchange.getRequestURI().getPath().endsWith("/personajes")) {
                        respond(exchange, 200, memberForSpeciesFilter(exchange.getRequestURI().getPath()
                                .substring("/api/v1/personajes/".length())), "");
                        return;
                    }
                    var query = exchange.getRequestURI().getRawQuery();
                    requests.add(query);
                    if (query.contains("especie=Human+%28formerly%29%2C+Ghost") && timeoutOnce.getAndSet(false)) {
                        try { releaseTimeout.await(10, TimeUnit.SECONDS); }
                        catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                        return;
                    }
                    var params = java.util.Arrays.stream(query.split("&")).map(pair -> pair.split("=", 2))
                            .collect(java.util.stream.Collectors.toMap(pair -> pair[0], pair -> pair[1]));
                    int size = Integer.parseInt(params.get("size"));
                    int page = Integer.parseInt(params.get("page"));
                    int total = query.contains("especie=Linaje") ? 0 : 21;
                    String items = java.util.stream.IntStream.range(0, Math.max(0, Math.min(size, total - (page - 1) * size)))
                            .mapToObj(index -> memberForSpeciesFilter(new java.util.UUID(0, (page - 1) * size + index + 1).toString()))
                            .collect(java.util.stream.Collectors.joining(","));
                    respond(exchange, 200, """
                            {"items":[%s],"page":%d,"size":%d,"total":%d,"total_pages":%d}
                            """.formatted(items, page, size, total, (total + size - 1) / size), "");
                }
            });
            server.start();
            var window = runOnFxThread(() -> {
                var previous = System.clearProperty("anuario.students.demo");
                var base = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
                try {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                    var scene = new Scene(root, 900, 645);
                    ResponsiveLayout.configureScene(scene);
                    var stage = new Stage();
                    stage.setScene(scene);
                    stage.show();
                    ((ToggleButton) scene.lookup("#students-nav")).fire();
                    return stage;
                } finally {
                    restoreProperty("anuario.students.demo", previous);
                    restoreProperty("anuario.api.base-url", base);
                }
            });
            try {
                var scene = window.getScene();
                await(() -> resultCount(scene).equals("1–10 de 21 resultados"));
                assertEquals(List.of("size=100&page=1"), requests);
                runOnFxThread(() -> {
                    assertEquals("Todas las especies", ((ComboBox<?>) scene.lookup("#speciesFilter")).getValue().toString());
                    select(scene, "#pageSize", 5);
                    return null;
                });
                await(() -> resultCount(scene).equals("1–5 de 21 resultados"));
                runOnFxThread(() -> { fire(scene, "#next"); return null; });
                await(() -> resultCount(scene).equals("6–10 de 21 resultados"));
                selectHouse(scene, "Gryffindor");
                await(() -> resultCount(scene).equals("1–5 de 21 resultados"));
                runOnFxThread(() -> {
                    select(scene, "#roleFilter", "Estudiante");
                    ((TextField) scene.lookup("#search")).setText("Álias");
                    return null;
                });
                String combined = "size=100&nombre=%C3%81lias&casa=Gryffindor&rol=Estudiante";
                await(() -> requests.getLast().equals(combined + "&page=1") && resultCount(scene).equals("1–5 de 21 resultados"));
                int beforeSpecies = requests.size();
                var speciesPicker = runOnFxThread(() -> (ComboBox<?>) scene.lookup("#speciesFilter"));
                runOnFxThread(() -> {
                    window.toFront();
                    window.requestFocus();
                    speciesPicker.requestFocus();
                    return null;
                });
                await(() -> window.isFocused() && (speciesPicker.isFocused() || speciesPicker.getEditor().isFocused()));
                runOnFxThread(() -> {
                    var combo = speciesPicker;
                    combo.show();
                    combo.getEditor().setText("hÓmbre");
                    assertTrue(combo.getItems().stream().anyMatch(value -> "Hombre lobo".equals(value.toString())));
                    combo.getEditor().setText("WEREWOLF");
                    assertTrue(combo.getItems().stream().anyMatch(value -> "Hombre lobo".equals(value.toString())));
                    assertEquals("Todas las especies", combo.getValue().toString());
                    return null;
                });
                await(() -> speciesPicker.isShowing()
                        && ((ComboBoxListViewSkin<?>) speciesPicker.getSkin()).getPopupContent().localToScreen(0, 0) != null);
                runOnFxThread(() -> { new Robot().keyType(KeyCode.ENTER); return null; });
                String werewolf = combined + "&especie=Human+%28werewolf%29";
                await(() -> requests.getLast().equals(werewolf + "&page=1") && resultCount(scene).equals("1–5 de 21 resultados"));
                assertEquals(beforeSpecies + 1, requests.size());
                runOnFxThread(() -> { fire(scene, "#next"); return null; });
                await(() -> resultCount(scene).equals("6–10 de 21 resultados"));
                assertEquals(werewolf + "&page=1", requests.getLast());
                runOnFxThread(() -> { selectTableDetail(scene, 0); return null; });
                await(() -> detailShows(scene, "Miembro de prueba"));
                int beforeUnavailable = requests.size();
                runOnFxThread(() -> {
                    fire(scene, "#back");
                    assertEquals("Álias", ((TextField) scene.lookup("#search")).getText());
                    assertEquals("Estudiante", ((ComboBox<?>) scene.lookup("#roleFilter")).getValue());
                    assertEquals("Hombre lobo", ((ComboBox<?>) scene.lookup("#speciesFilter")).getValue().toString());
                    assertEquals(2, ((ComboBox<?>) scene.lookup("#page")).getValue());
                    assertEquals(5, ((ComboBox<?>) scene.lookup("#pageSize")).getValue());
                    select(scene, "#speciesFilter", SpeciesCatalog.UNSPECIFIED);
                    assertEquals("Hombre lobo", ((ComboBox<?>) scene.lookup("#speciesFilter")).getValue().toString());
                    select(scene, "#speciesFilter", SpeciesCatalog.OTHER);
                    fire(scene, "#applySpeciesFilter");
                    assertTrue(textOf(scene, "#speciesFilterMessage").contains("1 y 60"));
                    ((TextField) scene.lookup("#customSpeciesFilter")).setText("Linaje ártico / mixto, (A)");
                    assertEquals(beforeUnavailable, requests.size());
                    fire(scene, "#applySpeciesFilter");
                    return null;
                });
                await(() -> resultCount(scene).equals("0 resultados"));
                assertEquals(combined + "&especie=Linaje+%C3%A1rtico+%2F+mixto%2C+%28A%29&page=1", requests.getLast());
                runOnFxThread(() -> {
                    assertEquals("No se han encontrado miembros que coincidan con los filtros seleccionados", textOf(scene, "#empty"));
                    fire(scene, "#clear");
                    return null;
                });
                await(() -> resultCount(scene).equals("1–5 de 21 resultados"));
                assertEquals(beforeUnavailable + 2, requests.size());
                assertEquals("size=100&page=1", requests.getLast());
                runOnFxThread(() -> {
                    assertEquals("", ((TextField) scene.lookup("#search")).getText());
                    assertEquals("Todos los roles", ((ComboBox<?>) scene.lookup("#roleFilter")).getValue());
                    assertEquals("Todas las especies", ((ComboBox<?>) scene.lookup("#speciesFilter")).getValue().toString());
                    assertEquals("", ((TextField) scene.lookup("#customSpeciesFilter")).getText());
                    assertTrue(!scene.lookup("#speciesCustomControls").isManaged());
                    select(scene, "#speciesFilter", SpeciesCatalog.forValue("Ghost"));
                    return null;
                });
                await(() -> requests.getLast().contains("especie=Human+%28formerly%29%2C+Ghost"),
                        () -> "No se solicitó la especie Fantasma. Última petición: " + requests.getLast());
                await(() -> scene.lookup("#listing .content-status").isVisible());
                runOnFxThread(() -> {
                    assertEquals("Tiempo de espera agotado.", textOf(scene, "#listing .content-status-secondary"));
                    assertTrue(!scene.lookup("#home-nav").isDisabled());
                    releaseTimeout.countDown();
                    fire(scene, "#listing #retryContentStatus");
                    return null;
                });
                await(() -> resultCount(scene).equals("1–5 de 21 resultados"));
                assertEquals("size=100&especie=Human+%28formerly%29%2C+Ghost&page=1", requests.getLast());
            } finally {
                releaseTimeout.countDown();
                runOnFxThread(() -> { window.close(); return null; });
                server.stop(0);
            }
        }
    }

    private static String memberForSpeciesFilter(String id) {
        return """
                {"id":"%s","nombre":"Miembro de prueba","casa":"Gryffindor","rol":"Estudiante","especie":"Human"}
                """.formatted(id).strip();
    }

    @Test
    void selectsSpeciesInTheExistingFormWithKeyboardAndMouse(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var fixture = new CrudFixture();
        fixture.server.start();
        var previousDemo = System.clearProperty("anuario.students.demo");
        var previousSettings = System.setProperty("anuario.api.settings", temp.resolve("api-url.txt").toString());
        var previousBase = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + fixture.server.getAddress().getPort());
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var legacy = new SpeciesPicker("Humans");
                assertEquals("Humano", legacy.comboBox().getValue().label());
                assertEquals("Humans", legacy.valueAgainst("Humans"));
                legacy.setStored("Human (Werewolf)");
                assertEquals("Hombre lobo", legacy.comboBox().getValue().label());
                legacy.comboBox().setValue(SpeciesCatalog.forValue("Centaur"));
                legacy.comboBox().setValue(SpeciesCatalog.forValue("Human (Werewolf)"));
                assertEquals("Human (Werewolf)", legacy.valueAgainst("Human (Werewolf)"));
                legacy.setStored("Human (Obscurial)");
                assertEquals(SpeciesCatalog.OTHER, legacy.comboBox().getValue());
                assertEquals("Human (Obscurial)", ((TextField) legacy.lookup("#customSpecies")).getText());
                assertEquals("Human (Obscurial)", legacy.valueAgainst("Human (Obscurial)"));

                var stage = new Stage();
                stage.setAlwaysOnTop(true);
                app.start(stage);
                ((ToggleButton) stage.getScene().lookup("#students-nav")).fire();
                return stage;
            });
            var scene = window.getScene();
            await(() -> resultCount(scene).equals("0 resultados"));
            resizeContent(window, 660, 500);
            var combo = runOnFxThread(() -> {
                fire(scene, "#create");
                var selector = (ComboBox<?>) scene.lookup("#memberSpecies");
                assertEquals(SpeciesCatalog.UNSPECIFIED, selector.getValue());
                assertTrue(!scene.lookup("#customSpecies").getParent().isManaged());
                selector.requestFocus();
                selector.show();
                selector.getEditor().setText("WEREWOLF");
                assertEquals(SpeciesCatalog.UNSPECIFIED, selector.getValue());
                assertEquals(List.of("Hombre lobo", "No especificada", "Otra"),
                        selector.getItems().stream().map(Object::toString).toList());
                sendKey(selector.getEditor(), KeyCode.DOWN);
                sendKey(selector.getEditor(), KeyCode.ENTER);
                assertEquals("Hombre lobo", selector.getValue().toString());
                selector.show();
                selector.getEditor().setText("texto sin coincidencia");
                sendKey(selector.getEditor(), KeyCode.ESCAPE);
                assertEquals("Hombre lobo", selector.getEditor().getText());
                assertEquals(16, selector.getItems().size());
                selector.show();
                selector.getEditor().setText("ONE-EIGHTH");
                assertEquals("Humano con ascendencia veela (1/8)", selector.getItems().getFirst().toString());
                sendKey(selector.getEditor(), KeyCode.DOWN);
                sendKey(selector.getEditor(), KeyCode.ENTER);
                assertEquals("Humano con ascendencia veela (1/8)", selector.getEditor().getText());
                return selector;
            });
            var otherCell = runOnFxThread(() -> {
                combo.show();
                combo.getEditor().setText("GIGÁNTE");
                var skin = (javafx.scene.control.skin.ComboBoxListViewSkin<?>) combo.getSkin();
                Parent popup = (Parent) skin.getPopupContent();
                popup.applyCss();
                popup.layout();
                assertEquals(List.of("Gigante", "Semigigante", "No especificada", "Otra"),
                        combo.getItems().stream().map(Object::toString).toList());
                return popup.lookupAll(".list-cell").stream().filter(javafx.scene.control.ListCell.class::isInstance)
                        .map(javafx.scene.control.ListCell.class::cast).filter(cell -> "Otra".equals(cell.getText()))
                        .findFirst().orElseThrow();
            });
            var popupRobot = runOnFxThread(() -> {
                var point = otherCell.localToScreen(otherCell.getWidth() / 2, otherCell.getHeight() / 2);
                var robot = new Robot();
                robot.mouseMove(point);
                return robot;
            });
            await(() -> combo.isShowing() && otherCell.isHover(),
                    () -> "La opción Otra no recibió el puntero. Popup abierto=" + combo.isShowing());
            runOnFxThread(() -> {
                popupRobot.mouseClick(MouseButton.PRIMARY);
                return null;
            });
            await(() -> SpeciesCatalog.OTHER.equals(combo.getValue()) && !combo.isShowing());
            runOnFxThread(() -> { scene.getWindow().requestFocus(); combo.requestFocus(); return null; });
            await(() -> scene.getWindow().isFocused());
            await(() -> scene.getFocusOwner() == combo || scene.getFocusOwner() == combo.getEditor());
            runOnFxThread(() -> { new Robot().keyType(KeyCode.TAB); return null; });
            await(() -> scene.getFocusOwner() == scene.lookup("#customSpecies"));
            runOnFxThread(() -> {
                var robot = new Robot();
                robot.keyPress(KeyCode.SHIFT);
                robot.keyType(KeyCode.TAB);
                robot.keyRelease(KeyCode.SHIFT);
                return null;
            });
            await(() -> scene.getFocusOwner() == combo || scene.getFocusOwner() == combo.getEditor());
            runOnFxThread(() -> {
                var custom = (TextField) scene.lookup("#customSpecies");
                assertTrue(custom.getParent().isVisible() && custom.getParent().isManaged());
                ((TextField) scene.lookup("#studentName")).setText("Borrador");
                select(scene, "#studentHouse", CharacterProfile.House.GRYFFINDOR);
                select(scene, "#memberRole", MemberEligibility.Role.STUDENT);
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("1 y 60"));
                custom.setText("á".repeat(61));
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("1 y 60"));
                custom.setText("Human");
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("«Humano»"));
                assertEquals(0, fixture.writes.size());
                custom.setText("Linaje ártico (mixto) / A-B");
                fixture.createStatus.set(422);
                fire(scene, "#saveStudent");
                return null;
            });
            await(() -> textOf(scene, "#studentFormError").contains("Revisa especie."));
            runOnFxThread(() -> {
                var custom = (TextField) scene.lookup("#customSpecies");
                assertEquals("Linaje ártico (mixto) / A-B", custom.getText());
                assertEquals("Linaje ártico (mixto) / A-B",
                        fixture.mapper.readTree(fixture.writes.getFirst().body()).path("especie").asText());
                select(scene, "#memberSpecies", SpeciesCatalog.UNSPECIFIED);
                assertTrue(!custom.getParent().isVisible() && !custom.getParent().isManaged());
                assertSpeciesLayout(scene, combo);
                assertEquals(1, fixture.writes.size());
                return null;
            });
            resizeContent(window, 1060, 740);
            Stage stage = window;
            runOnFxThread(() -> {
                assertSpeciesLayout(scene, combo);
                fire(scene, "#maximize");
                return null;
            });
            await(() -> "Restaurar".equals(scene.lookup("#maximize").getAccessibleText()));
            runOnFxThread(() -> {
                assertSpeciesLayout(scene, combo);
                var nationality = (ComboBox<?>) scene.lookup("#nationalityOptions");
                var add = (Button) scene.lookup("#addNationality");
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertTrue(add.getWidth() + 0.5 >= add.prefWidth(-1), "Añadir no debe truncarse");
                nationality.show();
                nationality.getEditor().setText("Irish");
                sendKey(nationality.getEditor(), KeyCode.DOWN);
                sendKey(nationality.getEditor(), KeyCode.ENTER);
                assertEquals("Irlandesa", ((es.legadoescamado.anuario.characters.NationalityCatalog.Entry)
                        nationality.getValue()).label());
                fire(scene, "#addNationality");
                assertEquals("Quitar nacionalidad Irlandesa",
                        scene.lookup("#removeNationality-IE").getAccessibleText());
                javafx.event.Event.fireEvent(combo, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_RELEASED,
                        "", "", KeyCode.F11, false, false, false, false));
                return null;
            });
            await(stage::isFullScreen);
            runOnFxThread(() -> {
                assertSpeciesLayout(scene, combo);
                sendKey(combo, KeyCode.ESCAPE);
                fire(scene, "#cancelStudent");
                fire(scene, "#confirmOperation");
                assertEquals(1, fixture.writes.size());
                fixture.createStatus.set(201);
                fire(scene, "#create");
                ((TextField) scene.lookup("#studentName")).setText("Ficha con especie propia");
                select(scene, "#studentHouse", CharacterProfile.House.GRYFFINDOR);
                select(scene, "#memberRole", MemberEligibility.Role.STUDENT);
                select(scene, "#memberSpecies", SpeciesCatalog.OTHER);
                ((TextField) scene.lookup("#customSpecies")).setText("Linaje ártico (mixto) / A-B");
                fire(scene, "#saveStudent");
                return null;
            });
            await(() -> detailShows(scene, "Ficha con especie propia")
                    && resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                assertEquals("Linaje ártico (mixto) / A-B", table.getColumns().get(2).getCellData(0));
                assertTrue(detailText(scene, "Linaje ártico (mixto) / A-B"));
                fire(scene, "#edit");
                assertEquals("Linaje ártico (mixto) / A-B", ((TextField) scene.lookup("#customSpecies")).getText());
                select(scene, "#memberSpecies", SpeciesCatalog.forValue("Centaur"));
                fire(scene, "#saveStudent");
                assertTrue(scene.lookup("#confirmationOverlay").lookupAll(".label").stream().map(Label.class::cast)
                        .anyMatch(label -> label.getText().equals("Especie: Linaje ártico (mixto) / A-B → Centauro")));
                fire(scene, "#cancelConfirmation");
                assertEquals("Centauro", ((ComboBox<?>) scene.lookup("#memberSpecies")).getValue().toString());
                assertEquals(2, fixture.writes.size());
                return null;
            });
        } finally {
            fixture.server.stop(0);
            if (window != null) {
                Stage stage = window;
                runOnFxThread(() -> { app.stop(); stage.close(); return null; });
            }
            restoreProperty("anuario.students.demo", previousDemo);
            restoreProperty("anuario.api.settings", previousSettings);
            restoreProperty("anuario.api.base-url", previousBase);
        }
    }

    private static void assertSpeciesLayout(Scene scene, ComboBox<?> combo) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertTrue(combo.getWidth() > 0 && scene.lookup("#saveStudent").isVisible());
        combo.show();
        Parent popup = (Parent) ((javafx.scene.control.skin.ComboBoxListViewSkin<?>) combo.getSkin()).getPopupContent();
        popup.applyCss();
        popup.layout();
        assertTrue(popup.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                .noneMatch(bar -> bar.isVisible() && bar.getOrientation() == Orientation.HORIZONTAL));
        combo.hide();
    }

    @Test
    void showsTheServiceOutageAndRestoresTheListingWithoutBlockingNavigation() throws Exception {
        var listingCalls = new AtomicInteger();
        var retryResponse = new java.util.concurrent.CountDownLatch(1);
        String member = """
                {"id":"12345678-0000-4000-8000-000000000001","nombre":"Miembro disponible","casa":"Gryffindor","rol":"Estudiante"}
                """;
        String postgresError = """
                {"status":503,"error":"SERVICIO_NO_DISPONIBLE","message":"No se pudo conectar con PostgreSQL."}
                """;
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(executor);
            server.createContext("/api/v1/health", exchange -> {
                try (exchange) {
                    var degraded = healthyHealth().replaceFirst("\"estado\":\"disponible\"", "\"estado\":\"degradado\"")
                            .replace("\"nombre\":\"basex\",\"estado\":\"disponible\"",
                                    "\"nombre\":\"basex\",\"estado\":\"no_disponible\"");
                    respond(exchange, 503, degraded, "");
                }
            });
            server.createContext("/api/v1/personajes", exchange -> {
                try (exchange) {
                    if (exchange.getRequestMethod().equals("POST")) {
                        respond(exchange, 503, postgresError, "draft-ref");
                    } else if (!exchange.getRequestURI().getPath().endsWith("/personajes")) {
                        respond(exchange, 503, """
                                {"status":503,"error":"SERVICIO_NO_DISPONIBLE","message":"No se pudo conectar con BaseX."}
                                """, "basex-ref");
                    } else switch (listingCalls.incrementAndGet()) {
                        case 2 -> respond(exchange, 503, postgresError, "postgres-ref");
                        case 3 -> {
                            try { retryResponse.await(6, TimeUnit.SECONDS); }
                            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                            respond(exchange, 503, "{}", "gateway-ref");
                        }
                        default -> respond(exchange, 200,
                                """
                                {"items":[%s],"page":1,"size":100,"total":1,"total_pages":1}
                                """.formatted(member), "");
                    }
                }
            });
            server.start();
            try {
                var scene = runOnFxThread(() -> {
                    var previous = System.clearProperty("anuario.students.demo");
                    var base = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
                    try {
                        Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                        var view = new Scene(root, 850, 620);
                        ResponsiveLayout.configureScene(view);
                        ((ToggleButton) view.lookup("#students-nav")).fire();
                        fire(view, "#refreshConnection");
                        return view;
                    } finally {
                        restoreProperty("anuario.students.demo", previous);
                        restoreProperty("anuario.api.base-url", base);
                    }
                });
                await(() -> resultCount(scene).equals("1–1 de 1 resultado")
                        && textOf(scene, "#connectionStatus").equals("API degradada"));
                runOnFxThread(() -> {
                    ((TextField) scene.lookup("#search")).setText("Miembro");
                    return null;
                });
                await(() -> scene.lookup("#listing .content-status").isVisible()
                        && textOf(scene, "#listing .content-status .content-status-secondary").equals("PostgreSQL no disponible."));
                runOnFxThread(() -> {
                    assertEquals("Servicio no disponible", textOf(scene, "#listing .content-status .content-status-title"));
                    assertEquals("En estos momentos no es posible acceder al servicio del Anuario Digital. Inténtalo de nuevo más tarde",
                            textOf(scene, "#listing .content-status .content-status-message"));
                    var table = (TableView<?>) scene.lookup("#table");
                    assertEquals(1, table.getItems().size());
                    assertTrue(!scene.lookup("#listingContent").isVisible() && !scene.lookup("#listing").isDisabled());
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    var status = scene.lookup("#listing .content-status");
                    var viewport = status.lookup(".viewport");
                    var card = status.lookup(".content-status-card");
                    var area = viewport.localToScene(viewport.getLayoutBounds());
                    var panel = card.localToScene(card.getLayoutBounds());
                    assertEquals(area.getCenterX(), panel.getCenterX(), 1);
                    assertEquals(area.getCenterY(), panel.getCenterY(), 1);
                    var retry = (Button) scene.lookup("#listing .content-status #retryContentStatus");
                    assertEquals("Reintentar conexión", retry.getText());
                    fire(scene, "#listing .content-status #retryContentStatus");
                    retry.fire();
                    assertEquals("Reconectando…", textOf(scene, "#listing .content-status .content-status-title"));
                    assertTrue(scene.lookup("#listing .content-status .content-status-progress").isVisible());
                    ((ToggleButton) scene.lookup("#home-nav")).fire();
                    assertTrue(((ToggleButton) scene.lookup("#home-nav")).isSelected());
                    ((ToggleButton) scene.lookup("#students-nav")).fire();
                    return null;
                });
                await(() -> listingCalls.get() == 3);
                retryResponse.countDown();
                await(() -> textOf(scene, "#listing .content-status .content-status-secondary")
                        .equals("FastAPI no disponible para esta consulta (HTTP 503)."));
                runOnFxThread(() -> { fire(scene, "#listing .content-status #retryContentStatus"); return null; });
                await(() -> !scene.lookup("#listing .content-status").isVisible() && resultCount(scene).equals("1–1 de 1 resultado"));
                runOnFxThread(() -> {
                    assertEquals("Miembro", ((TextField) scene.lookup("#search")).getText());
                    assertEquals("API degradada", textOf(scene, "#connectionStatus"));
                    selectTableDetail(scene, 0);
                    return null;
                });
                await(() -> detailStatusText(scene, ".content-status-secondary").equals("BaseX no disponible."));
                runOnFxThread(() -> {
                    fire(scene, "#back");
                    assertTrue(scene.lookup("#table").isVisible());
                    fire(scene, "#create");
                    ((TextField) scene.lookup("#studentName")).setText("Borrador conservado");
                    select(scene, "#studentHouse", CharacterProfile.House.GRYFFINDOR);
                    select(scene, "#memberRole", MemberEligibility.Role.STUDENT);
                    fire(scene, "#saveStudent");
                    return null;
                });
                await(() -> textOf(scene, "#studentFormError").contains("draft-ref"));
                runOnFxThread(() -> {
                    assertEquals("Borrador conservado", ((TextField) scene.lookup("#studentName")).getText());
                    assertTrue(!scene.lookup("#studentName").isDisabled());
                    assertEquals(4, listingCalls.get());
                    return null;
                });
            } finally {
                retryResponse.countDown();
                server.stop(0);
            }
        }
    }

    @Test
    void showsResponsiveDetailErrorsAndRetriesTheSameMember() throws Exception {
        var id = java.util.UUID.randomUUID();
        var row = """
                {"id":"%s","nombre":"Miembro de prueba","casa":"Gryffindor","rol":"Estudiante"}
                """.formatted(id).strip();
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var firstResponse = new java.util.concurrent.CountDownLatch(1);
        var secondResponse = new java.util.concurrent.CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(executor);
            server.createContext("/api/v1/personajes", exchange -> {
                try (exchange) {
                    if (exchange.getRequestURI().getPath().endsWith("/personajes")) {
                        respond(exchange, 200, """
                                {"items":[%s],"page":1,"size":100,"total":1,"total_pages":1}
                                """.formatted(row), "");
                        return;
                    }
                    requests.add(exchange.getRequestURI().getPath());
                    try {
                        switch (requests.size()) {
                            case 1 -> firstResponse.await(12, TimeUnit.SECONDS);
                            case 2 -> {
                                secondResponse.await(8, TimeUnit.SECONDS);
                                respond(exchange, 503, """
                                        {"status":503,"error":"SERVICIO_NO_DISPONIBLE","message":"No se pudo conectar con BaseX."}
                                        """, "service-reference");
                            }
                            case 3 -> respond(exchange, 404, "{}", "missing-reference");
                            case 4 -> respond(exchange, 200, "{}", "protocol-reference");
                            case 5 -> respond(exchange, 422, """
                                    {"status":422,"error":"DOCUMENTO_XML_INVALIDO","message":"Documento inválido."}
                                    """, "xsd-reference");
                            default -> respond(exchange, 200, row, "");
                        }
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            server.start();
            var window = runOnFxThread(() -> {
                var previous = System.clearProperty("anuario.students.demo");
                var base = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
                try {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                    var scene = new Scene(root, 920, 680);
                    ResponsiveLayout.configureScene(scene);
                    var stage = new Stage();
                    stage.setScene(scene);
                    stage.show();
                    ((ToggleButton) scene.lookup("#students-nav")).fire();
                    return stage;
                } finally {
                    restoreProperty("anuario.students.demo", previous);
                    restoreProperty("anuario.api.base-url", base);
                }
            });
            try {
                Scene scene = window.getScene();
                await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
                runOnFxThread(() -> {
                    selectTableDetail(scene, 0);
                    assertEquals("Cargando ficha…", detailStatusText(scene, ".content-status-title"));
                    return null;
                });
                await(() -> detailStatusText(scene, ".content-status-secondary").equals("Tiempo de espera de FastAPI agotado"));
                firstResponse.countDown();
                runOnFxThread(() -> {
                    assertEquals("No se ha podido cargar la ficha", detailStatusText(scene, ".content-status-title"));
                    assertEquals("El servidor está tardando demasiado en responder. Comprueba la conexión e inténtalo de nuevo",
                            detailStatusText(scene, ".content-status-message"));
                    assertDetailStatusLayout(scene);
                    window.setWidth(660);
                    window.setHeight(500);
                    return null;
                });
                await(() -> scene.getWidth() < 680 && scene.getHeight() < 510);
                runOnFxThread(() -> {
                    assertDetailStatusLayout(scene);
                    var retry = (Button) scene.lookup("#detail #retryContentStatus");
                    assertSame(retry, scene.getFocusOwner());
                    retry.fire();
                    retry.fire();
                    assertEquals("Cargando ficha…", detailStatusText(scene, ".content-status-title"));
                    assertTrue(scene.lookup("#back").isVisible() && !scene.lookup("#back").isDisabled());
                    assertTrue(retry.isDisabled());
                    return null;
                });
                await(() -> requests.size() == 2);
                secondResponse.countDown();
                assertDetailError(scene, "Uno de los servicios necesarios no está disponible.", "service-reference");
                assertEquals("BaseX no disponible.", runOnFxThread(() -> detailStatusText(scene, ".content-status-secondary")));
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                assertDetailError(scene, "El miembro solicitado ya no está disponible.", "missing-reference");
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                assertDetailError(scene, "No se ha podido cargar la información del miembro.", "protocol-reference");
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                assertDetailError(scene, "El complemento mágico incumple el esquema XSD.", "xsd-reference");
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                await(() -> detailShows(scene, "Miembro de prueba") && !scene.lookup("#detail .content-status").isVisible());
                runOnFxThread(() -> {
                    ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().select(1);
                    assertTrue(detailText(scene, "FastAPI no incluyó el complemento mágico en la respuesta."));
                    return null;
                });
                assertEquals(java.util.Collections.nCopies(6, "/api/v1/personajes/" + id), requests);
                server.stop(0);
                runOnFxThread(() -> { fire(scene, "#back"); selectTableDetail(scene, 0); return null; });
                await(() -> detailStatusText(scene, ".content-status-message").equals("No se ha podido conectar con el servidor."));
            } finally {
                firstResponse.countDown();
                secondResponse.countDown();
                server.stop(0);
                runOnFxThread(() -> { window.close(); return null; });
            }
        }
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String json, String reference)
            throws java.io.IOException {
        var bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (!reference.isEmpty()) exchange.getResponseHeaders().set("X-Request-ID", reference);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static String detailStatusText(Scene scene, String selector) {
        return textOf(scene, "#detail .content-status " + selector);
    }

    private void assertDetailError(Scene scene, String message, String reference) throws Exception {
        await(() -> detailStatusText(scene, ".content-status-message").equals(message));
        runOnFxThread(() -> {
            assertTrue(scene.lookup("#detail .content-status").lookupAll(".content-status-secondary").stream()
                    .map(Label.class::cast).anyMatch(label -> label.isVisible()
                            && label.getText().equals("Referencia de petición: " + reference)));
            return null;
        });
    }

    private static void assertDetailStatusLayout(Scene scene) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        var status = scene.lookup("#detail .content-status");
        var area = status.lookup(".viewport");
        var card = status.lookup(".content-status-card");
        var viewport = area.localToScene(area.getLayoutBounds());
        var panel = card.localToScene(card.getLayoutBounds());
        assertEquals(viewport.getCenterX(), panel.getCenterX(), 1);
        assertEquals(viewport.getCenterY(), panel.getCenterY(), 1);
        assertTrue(panel.getMinX() >= viewport.getMinX() && panel.getMaxX() <= viewport.getMaxX());
        assertTrue(panel.getMinY() >= viewport.getMinY() && panel.getMaxY() <= viewport.getMaxY());
        var back = scene.lookup("#back");
        var backBounds = back.localToScene(back.getLayoutBounds());
        assertTrue(back.isVisible() && backBounds.getMinY() >= viewport.getMaxY());
        assertTrue(backBounds.getMinX() < panel.getMinX());
        assertEquals(backBounds.getHeight(), status.lookup("#retryContentStatus").getLayoutBounds().getHeight(), 2);
        assertTrue(status.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance)
                .map(ScrollBar.class::cast).noneMatch(bar -> bar.isVisible() && bar.getOrientation() == Orientation.HORIZONTAL));
    }

    @Test
    void ignoresObsoleteSearchAndDetailResponses() throws Exception {
        var searches = new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<CharacterRepository.Page>>();
        var details = new java.util.concurrent.ConcurrentHashMap<java.util.UUID,
                java.util.concurrent.CompletableFuture<java.util.Optional<CharacterProfile>>>();
        CharacterRepository repository = new CharacterRepository() {
            @Override
            public java.util.concurrent.CompletionStage<Page> search(Query query) {
                return searches.computeIfAbsent(query.text(), key -> new java.util.concurrent.CompletableFuture<>());
            }

            @Override
            public java.util.concurrent.CompletionStage<java.util.Optional<CharacterProfile>> findById(java.util.UUID id) {
                return details.computeIfAbsent(id, key -> new java.util.concurrent.CompletableFuture<>());
            }
        };
        var scene = runOnFxThread(() -> {
            var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/students.fxml"), Texts.bundle());
            Parent page = loader.load();
            var view = new Scene(page, 850, 620);
            ResponsiveLayout.configureScene(view);
            loader.<StudentsController>getController().open(repository, false);
            page.applyCss();
            page.layout();
            ((TextField) view.lookup("#search")).setText("nombre anterior");
            return view;
        });
        await(() -> searches.containsKey("nombre anterior"));
        runOnFxThread(() -> { ((TextField) scene.lookup("#search")).setText("alias actual"); return null; });
        await(() -> searches.containsKey("alias actual"));
        var earlier = sampleMember("Consulta anterior");
        var first = sampleMember("Primera ficha");
        var second = sampleMember("Segunda ficha");
        searches.get("alias actual").complete(new CharacterRepository.Page(java.util.List.of(first, second), 2));
        await(() -> resultCount(scene).equals("1–2 de 2 resultados"));
        searches.get("nombre anterior").complete(new CharacterRepository.Page(java.util.List.of(earlier), 1));
        runOnFxThread(() -> {
            assertEquals("1–2 de 2 resultados", resultCount(scene));
            selectTableDetail(scene, 0);
            fire(scene, "#back");
            selectTableDetail(scene, 1);
            return null;
        });
        details.get(second.id()).complete(java.util.Optional.of(second));
        await(() -> detailShows(scene, second.nombre()));
        details.get(first.id()).complete(java.util.Optional.of(first));
        runOnFxThread(() -> {
            assertTrue(detailShows(scene, second.nombre()));
            return null;
        });
    }

    private static CharacterProfile sampleMember(String name) {
        return new CharacterProfile(java.util.UUID.randomUUID(), name, CharacterProfile.House.GRYFFINDOR,
                "Estudiante", null, null, null, null, null, null, null, null, null, java.util.List.of(),
                null, java.util.List.of());
    }

    private void selectTableDetail(Scene scene, int index) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        var table = (TableView<?>) scene.lookup("#table");
        studentRow(table, index).lookupAll(".button").stream().map(Button.class::cast)
                .filter(button -> "Consultar ficha".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    @Test
    void confirmsSelectedGalleryDeletionAndDisposesTheDeletedVideo(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var source = new es.legadoescamado.anuario.characters.MockCharacterRepository(dir.resolve("personajes.json"));
        var member = source.searchMembers(new CharacterRepository.Query("Harry Potter", null, null, 0, 10, java.util.List.of()))
                .toCompletableFuture().get(5, TimeUnit.SECONDS).items().getFirst();
        var media = es.legadoescamado.anuario.characters.MediaRepository.Kind.IMAGE;
        java.nio.file.Path image = java.nio.file.Path.of("src/test/resources/demo/media/Retrato ilustrado.png");
        member = source.importMedia(member.id(), media, java.util.List.of(image), null)
                .toCompletableFuture().get(5, TimeUnit.SECONDS);
        Path video = dir.resolve("video-prueba.mp4");
        java.nio.file.Files.copy(Path.of("src/test/resources/demo/media/Prueba de color.mp4"), video);
        member = source.importMedia(member.id(), es.legadoescamado.anuario.characters.MediaRepository.Kind.VIDEO,
                List.of(video), 4_000L).toCompletableFuture().get(5, TimeUnit.SECONDS);
        var selected = member;
        var before = source.findMedia(selected.id()).toCompletableFuture().get(5, TimeUnit.SECONDS);
        var saved = new java.util.concurrent.atomic.AtomicReference<CharacterProfile>();
        var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/student-media.fxml"), Texts.bundle());
        Stage stage = runOnFxThread(() -> {
            var scene = new Scene(new ConfirmationDialog(loader.load()), 1060, 740);
            ResponsiveLayout.configureScene(scene);
            var window = new Stage();
            window.setScene(scene);
            window.show();
            var controller = loader.<StudentMediaController>getController();
            controller.configure(source, saved::set);
            controller.showMember(selected);
            controller.setActive(true);
            return window;
        });
        try {
            Scene scene = stage.getScene();
            String remove = "Eliminar " + image.getFileName();
            await(() -> scene.getRoot().lookupAll(".button").stream().anyMatch(node -> remove.equals(node.getAccessibleText())));
            runOnFxThread(() -> {
                var button = (Button) scene.getRoot().lookupAll(".button").stream()
                        .filter(node -> remove.equals(node.getAccessibleText())).findFirst().orElseThrow();
                button.fire();
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                saveSnapshot(scene, "multimedia-confirmar-eliminacion.png");
                fire(scene, "#cancelConfirmation");
                assertNull(saved.get());
                button.fire();
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> saved.get() != null);
            var after = source.findMedia(selected.id()).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(before.stream().filter(item -> !item.name().equals(image.getFileName().toString())).toList(), after);
            assertEquals(selected.fotografia(), saved.get().fotografia());
            await(() -> scene.lookup("#deleteVideo") != null);
            runOnFxThread(() -> {
                var button = (Button) scene.lookup("#deleteVideo");
                assertEquals("Eliminar vídeo", button.getTooltip().getText());
                assertTrue(button.getGraphic() != null);
                scene.lookup("#videoGallery").lookupAll(".button").stream().map(Button.class::cast)
                        .filter(control -> control.getText().equals("Reproducir")).findFirst().orElseThrow().fire();
                return null;
            });
            await(() -> scene.lookup("#playVideo") instanceof Button button && !button.isDisabled(),
                    () -> textOf(scene, "#videoStatus"));
            var playback = runOnFxThread(() -> ((MediaView) ((javafx.scene.layout.StackPane) scene.lookup("#videoViewport"))
                    .getChildren().getFirst()).getMediaPlayer());
            runOnFxThread(() -> { fire(scene, "#playVideo"); return null; });
            await(() -> playback.getStatus() == MediaPlayer.Status.PLAYING);
            runOnFxThread(() -> {
                fire(scene, "#deleteVideo");
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                saveSnapshot(scene, "video-confirmar-eliminacion.png");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> playback.getStatus() == MediaPlayer.Status.DISPOSED && scene.lookup("#addVideo") != null
                    && scene.lookup("#videoGallery") == null && scene.lookup("#preview") == null);
            assertEquals(after.stream().filter(item -> !item.name().equals(video.getFileName().toString())).toList(),
                    source.findMedia(selected.id()).toCompletableFuture().get(5, TimeUnit.SECONDS));
        } finally {
            runOnFxThread(() -> { loader.<StudentMediaController>getController().setActive(false); stage.close(); return null; });
        }
    }

    @Test
    void removingCustomPortraitRefreshesTheDetailViewerAndList(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path store = dir.resolve("personajes.json");
        var source = new es.legadoescamado.anuario.characters.MockCharacterRepository(store);
        var query = new CharacterRepository.Query("Inés Tejeda", null, null, 0, 10, List.of());
        var original = source.searchMembers(query).toCompletableFuture().get(5, TimeUnit.SECONDS).items().getFirst();
        Path custom = Path.of("src/test/resources/demo/media/Cartel del anuario.png");
        var updated = source.importMedia(original.id(), es.legadoescamado.anuario.characters.MediaRepository.Kind.PROFILE,
                List.of(custom), null).toCompletableFuture().get(5, TimeUnit.SECONDS);
        String oldDemo = System.setProperty("anuario.students.demo", "true");
        String oldStore = System.setProperty("anuario.students.store", store.toString());
        String oldSettings = System.setProperty("anuario.api.settings", dir.resolve("api.txt").toString());
        String oldUrl = System.setProperty("anuario.api.base-url", "http://127.0.0.1:1");
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var stage = new Stage();
                app.start(stage);
                var scene = stage.getScene();
                ((ToggleButton) scene.lookup("#media-nav")).fire();
                ((TextField) scene.lookup("#search")).setText(query.text());
                return stage;
            });
            var scene = window.getScene();
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                assertEquals(updated.fotografia(), ((CharacterProfile) table.getItems().getFirst()).fotografia());
                table.getSelectionModel().selectFirst();
                dispatchKey(table, KeyEvent.KEY_PRESSED, KeyCode.ENTER);
                return null;
            });
            await(() -> scene.lookup("#deleteProfilePhoto") != null && scene.lookup("#imageGallery") != null);
            runOnFxThread(() -> {
                fire(scene, "#deleteProfilePhoto");
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> scene.lookup("#deleteProfilePhoto") == null && scene.lookup("#imageGallery") != null
                    && hasPortrait(scene.lookup(".detail-portrait"), "Retrato%20ilustrado.png"));
            runOnFxThread(() -> {
                var portrait = (Button) scene.getRoot().lookupAll(".button").stream()
                        .filter(node -> "Ampliar fotografía de perfil".equals(node.getAccessibleText()))
                        .findFirst().orElseThrow();
                assertTrue(!portrait.isDisabled());
                portrait.fire();
                return null;
            });
            await(() -> hasPortrait(scene.lookup("#preview"), "Retrato%20ilustrado.png"));
            runOnFxThread(() -> { fire(scene, "#closeMediaViewer"); fire(scene, "#back"); return null; });
            await(() -> scene.getRoot().lookupAll(".table-portrait").stream()
                    .anyMatch(node -> hasPortrait(node, "Retrato%20ilustrado.png")));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                assertEquals(original.fotografia(), ((CharacterProfile) table.getItems().getFirst()).fotografia());
                return null;
            });
        } finally {
            var stage = window;
            runOnFxThread(() -> {
                app.stop();
                if (stage != null) stage.close();
                return null;
            });
            restoreProperty("anuario.students.demo", oldDemo);
            restoreProperty("anuario.students.store", oldStore);
            restoreProperty("anuario.api.settings", oldSettings);
            restoreProperty("anuario.api.base-url", oldUrl);
        }
    }

    private static boolean hasPortrait(Node root, String fileName) {
        return root != null && root.lookupAll(".image-view").stream().filter(ImageView.class::isInstance)
                .map(ImageView.class::cast).map(ImageView::getImage).filter(java.util.Objects::nonNull)
                .anyMatch(image -> image.getProgress() == 1 && !image.isError() && image.getUrl().endsWith(fileName));
    }

    @Test
    void editsMembersAndLocationsThroughExistingScreensAgainstIsolatedHttp() throws Exception {
        var fixture = new CrudFixture();
        fixture.server.start();
        Stage stage = null;
        try {
            stage = runOnFxThread(() -> {
                var previous = System.clearProperty("anuario.students.demo");
                var base = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + fixture.server.getAddress().getPort());
                try {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                    var scene = new Scene(new ConfirmationDialog(root), 850, 620);
                    ResponsiveLayout.configureScene(scene);
                    var window = new Stage();
                    window.setScene(scene);
                    window.show();
                    ((ToggleButton) scene.lookup("#students-nav")).fire();
                    return window;
                } finally {
                    restoreProperty("anuario.students.demo", previous);
                    restoreProperty("anuario.api.base-url", base);
                }
            });
            var scene = stage.getScene();
            await(() -> resultCount(scene).equals("0 resultados"));
            runOnFxThread(() -> {
                fire(scene, "#create");
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                saveSnapshot(scene, "auditoria-alta.png");
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("nombre"));
                ((TextField) scene.lookup("#studentName")).setText("Miembro aislado");
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("casa"));
                select(scene, "#studentHouse", CharacterProfile.House.SLYTHERIN);
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("rol"));
                select(scene, "#memberRole", MemberEligibility.Role.STUDENT);
                var birth = (javafx.scene.control.DatePicker) scene.lookup("#confirmedBirthDate");
                birth.getEditor().setText("31/02/1980");
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("fecha válida"));
                fire(scene, "#clearBirthDate");
                select(scene, "#memberSpecies", SpeciesCatalog.forValue("Human (Werewolf)"));
                assertEquals(0, fixture.writes.size());
                fire(scene, "#saveStudent");
                fire(scene, "#saveStudent");
                return null;
            });
            await(() -> detailShows(scene, "Miembro aislado"));
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            assertEquals(1, fixture.writes.size());
            assertEquals("POST", fixture.writes.getFirst().method());
            assertEquals("Human (werewolf)", fixture.mapper.readTree(fixture.writes.getFirst().body()).path("especie").asText());
            runOnFxThread(() -> {
                ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().select(2);
                return null;
            });
            await(() -> scene.getRoot().lookupAll(".media-frame").stream()
                    .anyMatch(node -> node instanceof Button b && b.getGraphic() != null));
            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookupAll(".media-frame").stream()
                        .filter(node -> "Ampliar imagen 1".equals(node.getAccessibleText())).findFirst().orElseThrow()).fire();
                return null;
            });
            await(() -> scene.getRoot().lookupAll(".media-viewer .image-view").stream()
                    .filter(javafx.scene.image.ImageView.class::isInstance)
                    .map(javafx.scene.image.ImageView.class::cast).map(javafx.scene.image.ImageView::getImage)
                    .anyMatch(image -> image != null && !image.isError() && image.getProgress() == 1 && image.getWidth() > 0));
            runOnFxThread(() -> {
                fire(scene, "#zoomMedia");
                saveSnapshot(scene, "auditoria-visor.png");
                fire(scene, "#closeMediaViewer");
                return null;
            });
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                var listed = (CharacterProfile) table.getItems().getFirst();
                assertEquals("Miembro aislado", listed.nombre());
                assertEquals("Hombre lobo", table.getColumns().get(2).getCellData(0));
                assertTrue(detailText(scene, "Hombre lobo"));
                return null;
            });
            int tabCount = runOnFxThread(() -> ((TabPane) scene.lookup("#detailTabs")).getTabs().size());
            for (int i = 0; i < tabCount; i++) {
                int index = i;
                runOnFxThread(() -> {
                    ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().select(index);
                    return null;
                });
                if (index == 2) await(() -> detailText(scene, "image/png · 42 bytes"));
                runOnFxThread(() -> {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertEquals(index == 0, scene.lookup("#edit").isVisible());
                    assertEquals(index == 0, scene.lookup("#edit").isManaged());
                    assertEquals(index == 0, scene.lookup("#deleteMember").isVisible());
                    assertEquals(index == 0, scene.lookup("#deleteMember").isManaged());
                    assertTrue(scene.lookup("#back").isVisible());
                    if (index == 1) {
                        assertTrue(detailText(scene, "Ciervo de prueba"));
                        assertTrue(detailText(scene, "Revisión 1"));
                        assertTrue(scene.lookup("#documentAction").isDisabled());
                        assertFalse(scene.lookup("#documentAction").isVisible());
                    }
                    if (index == 2) assertTrue(detailText(scene, "image/png · 42 bytes"));
                    return null;
                });
            }
            runOnFxThread(() -> {
                var tabs = (TabPane) scene.lookup("#detailTabs");
                tabs.getSelectionModel().selectFirst();
                fire(scene, "#edit");
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var avatar = scene.lookup(".form-portrait").getLayoutBounds();
                assertTrue(avatar.getWidth() > 35);
                assertEquals(avatar.getWidth(), avatar.getHeight(), 1);
                saveSnapshot(scene, "ethazi-editar-miembro.png");
                fire(scene, "#saveStudent");
                assertTrue(textOf(scene, "#studentFormError").contains("No hay cambios"));
                select(scene, "#studentHouse", CharacterProfile.House.GRYFFINDOR);
                fire(scene, "#saveStudent");
                fire(scene, "#cancelConfirmation");
                assertEquals(CharacterProfile.House.GRYFFINDOR, ((ComboBox<?>) scene.lookup("#studentHouse")).getValue());
                assertEquals(1, fixture.writes.size());
                fire(scene, "#saveStudent");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> scene.lookup("#reviewMember") != null && scene.lookup("#reviewMember").isVisible());
            runOnFxThread(() -> {
                assertEquals(CharacterProfile.House.GRYFFINDOR, ((ComboBox<?>) scene.lookup("#studentHouse")).getValue());
                assertTrue(scene.lookup("#saveStudent").isDisabled());
                fire(scene, "#reviewMember");
                return null;
            });
            await(() -> scene.lookup("#reviewMemberDraft").isVisible());
            runOnFxThread(() -> {
                fire(scene, "#reviewMemberDraft");
                assertEquals("Nombre vigente", ((TextField) scene.lookup("#studentName")).getText());
                fire(scene, "#saveStudent");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> detailShows(scene, "Nombre vigente"));
            assertEquals("\"1\"", fixture.writes.get(1).version());
            assertEquals("\"2\"", fixture.writes.get(2).version());
            assertEquals("{\"casa\":\"Gryffindor\"}", fixture.writes.get(2).body());
            runOnFxThread(() -> {
                ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().select(3);
                fire(scene, "#addLocation");
                ((TextField) scene.lookup("#locationName")).setText("Prueba");
                ((TextField) scene.lookup("#locationLat")).setText("10");
                ((TextField) scene.lookup("#locationLon")).setText("10");
                fire(scene, "#saveLocation");
                fire(scene, "#cancelConfirmation");
                assertEquals(3, fixture.writes.size());
                fire(scene, "#saveLocation");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> scene.lookup("#locationMap") != null);
            assertEquals("\"3\"", fixture.writes.get(3).version());
            runOnFxThread(() -> {
                fire(scene, "#editLocation");
                ((TextField) scene.lookup("#locationLat")).setText("-43,262985");
                fire(scene, "#saveLocation");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> scene.lookup("#locationMap") != null && detailText(scene, "-43.262985"));
            runOnFxThread(() -> {
                fire(scene, "#deleteLocation");
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> scene.lookup("#addLocation") != null && scene.lookup("#locationMap") == null);
            assertEquals("null", fixture.writes.get(5).body());
            runOnFxThread(() -> {
                ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().selectFirst();
                fire(scene, "#deleteMember");
                fire(scene, "#cancelConfirmation");
                assertEquals(6, fixture.writes.size());
                fire(scene, "#deleteMember");
                fire(scene, "#confirmOperation");
                fire(scene, "#deleteMember");
                return null;
            });
            await(() -> scene.lookup("#table").isVisible() && resultCount(scene).equals("0 resultados"));
            assertEquals(7, fixture.writes.size());
            assertEquals("DELETE", fixture.writes.getLast().method());
            assertEquals(null, fixture.writes.getLast().version());
        } finally {
            fixture.server.stop(0);
            if (stage != null) {
                Stage window = stage;
                runOnFxThread(() -> { window.close(); return null; });
            }
        }
    }

    private static void fire(Scene scene, String selector) {
        ((Button) scene.lookup(selector)).fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private static String textOf(Scene scene, String selector) {
        return ((Label) scene.lookup(selector)).getText();
    }

    @SuppressWarnings("unchecked")
    private static <T> void select(Scene scene, String selector, T value) {
        ((ComboBox<T>) scene.lookup(selector)).setValue(value);
    }

    private static final class CrudFixture {
        private static final String ID = "12345678-0000-4000-8000-000000000001";
        private final com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        private final com.sun.net.httpserver.HttpServer server;
        private final java.util.List<Write> writes = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final AtomicInteger createStatus = new AtomicInteger(201);
        private com.fasterxml.jackson.databind.node.ObjectNode member;
        private int version;

        private record Write(String method, String body, String version) {}

        CrudFixture() throws java.io.IOException {
            server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/personajes", this::handle);
            server.createContext("/api/v1/multimedia/12345678-0000-4000-8000-000000000002/contenido", exchange -> {
                try (exchange; var stream = getClass().getResourceAsStream("/demo/media/Retrato ilustrado.png")) {
                    if (!"GET".equals(exchange.getRequestMethod())) {
                        exchange.sendResponseHeaders(405, -1);
                        return;
                    }
                    var bytes = stream.readAllBytes();
                    exchange.getResponseHeaders().set("Content-Type", "image/png");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
        }

        private void handle(com.sun.net.httpserver.HttpExchange exchange) throws java.io.IOException {
            try (exchange) {
                var method = exchange.getRequestMethod();
                int status = 200;
                var output = mapper.createObjectNode();
                var path = exchange.getRequestURI().getPath();
                if (method.equals("GET")) {
                    if (path.endsWith("/personajes")) {
                        var items = output.putArray("items");
                        if (member != null) items.add(member);
                        int count = items.size();
                        output.put("page", 1).put("size", 100).put("total", count).put("total_pages", count);
                    } else if (member == null) status = 404;
                    else output = member;
                } else {
                    String body = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    writes.add(new Write(method, body, exchange.getRequestHeaders().getFirst("If-Match")));
                    switch (method) {
                        case "POST" -> {
                            status = createStatus.get();
                            if (status == 201) {
                                member = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(body);
                                member.put("id", ID).put("version", ++version);
                                member.putObject("magia").put("patronus", "Ciervo de prueba").put("historia", "").put("revision", 1)
                                        .putArray("varitas").add("Varita de prueba");
                                var multimedia = member.putObject("multimedia");
                                multimedia.putArray("imagenes").addObject()
                                        .put("id", "12345678-0000-4000-8000-000000000002").put("tipo", "galeria")
                                        .put("mime", "image/png").put("bytes", 42).put("fecha", "2026-01-01T00:00:00Z");
                                multimedia.putArray("videos");
                            } else output.put("status", status).put("error", "ERROR_VALIDACION")
                                    .put("message", "Petición inválida. especie: Valor rechazado");
                        }
                        case "PATCH" -> {
                            if (version == 1) {
                                member.put("nombre", "Nombre vigente").put("version", ++version);
                                status = 409;
                            } else {
                                member.setAll((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(body));
                                member.put("version", ++version);
                            }
                        }
                        case "PUT" -> member.set("ubicacion_muggle", mapper.readTree(body));
                        case "DELETE" -> { member = null; status = 204; }
                        default -> throw new IllegalStateException(method);
                    }
                    if (method.equals("PUT")) member.put("version", ++version);
                    if (member != null && status < 300) output = member;
                }
                exchange.getResponseHeaders().set("ETag", "\"" + version + "\"");
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] json = mapper.writeValueAsBytes(output);
                exchange.sendResponseHeaders(status, status == 204 ? -1 : json.length);
                if (status != 204) exchange.getResponseBody().write(json);
            }
        }
    }

    @Test
    void remainsInteractiveDuringSlowHealthAndIgnoresSupersededPreview() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var replied = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/api/v1/health", exchange -> {
            try (exchange) {
                entered.countDown();
                if (!release.await(6, TimeUnit.SECONDS)) return;
                exchange.sendResponseHeaders(502, -1);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                replied.countDown();
            }
        });
        server.start();
        var app = new AnuarioApp();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            app.start(stage);
            return stage;
        });
        try {
            var scene = window.getScene();
            runOnFxThread(() -> {
                ((ToggleButton) scene.lookup("#settings-nav")).fire();
                return null;
            });
            await(() -> !scene.lookup("#refreshConnection").isDisabled());
            runOnFxThread(() -> {
                ((TextField) scene.lookup("#apiUrl")).setText("http://127.0.0.1:" + server.getAddress().getPort());
                ((Button) scene.lookup("#testApiConnection")).fire();
                return null;
            });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            long requestStarted = System.nanoTime();
            runOnFxThread(() -> {
                assertTrue(((Label) scene.lookup("#apiSettingsResult")).getText().contains("Comprobando"));
                sendKey(scene.lookup("#about-nav"), KeyCode.ENTER);
                assertTrue(((ToggleButton) scene.lookup("#about-nav")).isSelected());
                double width = window.getWidth();
                window.setWidth(width - 30);
                assertEquals(width - 30, window.getWidth(), 1);
                var maximize = (Button) scene.lookup("#maximize");
                maximize.fire();
                assertEquals("Restaurar", maximize.getAccessibleText());
                maximize.fire();
                assertEquals("Maximizar", maximize.getAccessibleText());
                javafx.event.Event.fireEvent(scene.lookup("#about-nav"), new javafx.scene.input.KeyEvent(
                        javafx.scene.input.KeyEvent.KEY_RELEASED, "", "", KeyCode.F11, false, false, false, false));
                return null;
            });
            await(window::isFullScreen);
            runOnFxThread(() -> {
                sendKey(scene.lookup("#about-nav"), KeyCode.ESCAPE);
                return null;
            });
            await(() -> !window.isFullScreen());
            var feedback = runOnFxThread(() -> {
                sendKey(scene.lookup("#settings-nav"), KeyCode.ENTER);
                var settings = ((ScrollPane) scene.lookup("#viewport")).getContent();
                ((TextField) settings.lookup("#apiUrl")).setText("https://example.invalid/another-server");
                return new javafx.util.Pair<>((Label) settings.lookup("#apiSettingsResult"),
                        (Button) settings.lookup("#testApiConnection"));
            });
            long remaining = TimeUnit.SECONDS.toNanos(2) - (System.nanoTime() - requestStarted);
            if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            assertEquals(1L, replied.getCount());
            release.countDown();
            assertTrue(replied.await(2, TimeUnit.SECONDS));
            Thread.sleep(350);
            runOnFxThread(() -> {
                assertFalse(feedback.getKey().getText().contains("HTTP 502"));
                assertFalse(feedback.getValue().isDisabled());
                return null;
            });
        } finally {
            release.countDown();
            server.stop(0);
            runOnFxThread(() -> { app.stop(); window.close(); return null; });
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "anuario.api.real-test", matches = "true")
    void displaysRealFastApiHealthAndCanCheckAgain() throws Exception {
        var app = new AnuarioApp();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            app.start(stage);
            return stage;
        });
        try {
            var scene = window.getScene();
            await(() -> ((Label) scene.lookup("#connectionStatus")).getText().startsWith("API disponible"));
            runOnFxThread(() -> {
                assertEquals("FastAPI v0.1.0", ((Label) scene.lookup("#connectionDetail")).getText());
                assertEquals("PostgreSQL y BaseX disponibles.", ((Label) scene.lookup("#connectionSecondary")).getText());
                assertEquals(((Region) scene.lookup(".connection-panel")).getPrefHeight(),
                        ((Region) scene.lookup(".connection-panel")).getHeight(), 1);
                return null;
            });
            runOnFxThread(() -> {
                ((Button) scene.lookup("#refreshConnection")).fire();
                assertTrue(scene.lookup("#refreshConnection").isDisabled());
                ((ToggleButton) scene.lookup("#settings-nav")).fire();
                return null;
            });
            await(() -> {
                String result = ((Label) scene.lookup("#apiSettingsResult")).getText();
                return result.contains("PostgreSQL · Disponible") && result.contains("BaseX · Disponible")
                        && result.contains("Referencia de petición") && result.contains("Versión");
            });
            runOnFxThread(() -> {
                saveSnapshot(scene, "r3-02-fastapi-settings.png");
                return null;
            });
        } finally {
            runOnFxThread(() -> { app.stop(); window.close(); return null; });
        }
    }

    @Test
    void rendersAllConnectionStatesWithoutResizingTheSidebarPanel(@org.junit.jupiter.api.io.TempDir Path tempDir)
            throws Exception {
        var responseBody = new java.util.concurrent.atomic.AtomicReference<>(healthyHealth());
        var responseCode = new java.util.concurrent.atomic.AtomicInteger(200);
        var pendingRequest = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch>();
        var requestEntered = new java.util.concurrent.CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/health", exchange -> {
            var gate = pendingRequest.get();
            if (gate != null) {
                requestEntered.countDown();
                try { gate.await(3, TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            byte[] body = responseBody.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(responseCode.get(), body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        String oldBase = System.getProperty("anuario.api.base-url");
        String oldSettings = System.getProperty("anuario.api.settings");
        String oldStore = System.getProperty("anuario.students.store");
        System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
        System.setProperty("anuario.api.settings", tempDir.resolve("api-url.txt").toString());
        System.setProperty("anuario.students.store", tempDir.resolve("members.json").toString());
        var app = new AnuarioApp();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            app.start(stage);
            return stage;
        });
        try {
            var scene = window.getScene();
            await(() -> ((Label) scene.lookup("#connectionStatus")).getText().equals("API disponible"));
            double panelHeight = runOnFxThread(() -> scene.lookup(".connection-panel").getBoundsInParent().getHeight());
            runOnFxThread(() -> {
                assertEquals("FastAPI v0.1.0", ((Label) scene.lookup("#connectionDetail")).getText());
                assertEquals("PostgreSQL y BaseX disponibles.", ((Label) scene.lookup("#connectionSecondary")).getText());
                return null;
            });

            responseBody.set(degradedHealth());
            responseCode.set(503);
            runOnFxThread(() -> { ((Button) scene.lookup("#refreshConnection")).fire(); return null; });
            await(() -> ((Label) scene.lookup("#connectionStatus")).getText().equals("API degradada"));
            runOnFxThread(() -> {
                assertEquals("FastAPI responde.", ((Label) scene.lookup("#connectionDetail")).getText());
                assertEquals("No disponible: PostgreSQL", ((Label) scene.lookup("#connectionSecondary")).getText());
                assertEquals(panelHeight, scene.lookup(".connection-panel").getBoundsInParent().getHeight(), 1);
                return null;
            });

            responseBody.set(healthyHealth());
            responseCode.set(200);
            pendingRequest.set(new java.util.concurrent.CountDownLatch(1));
            runOnFxThread(() -> { ((Button) scene.lookup("#refreshConnection")).fire(); return null; });
            assertTrue(requestEntered.await(2, TimeUnit.SECONDS));
            runOnFxThread(() -> {
                assertEquals("Comprobando conexión…", ((Label) scene.lookup("#connectionStatus")).getText());
                assertEquals("Consultando FastAPI...", ((Label) scene.lookup("#connectionDetail")).getText());
                assertEquals("Esperando respuesta.", ((Label) scene.lookup("#connectionSecondary")).getText());
                assertTrue(((Button) scene.lookup("#refreshConnection")).isDisabled());
                assertEquals(panelHeight, scene.lookup(".connection-panel").getBoundsInParent().getHeight(), 1);
                ((ToggleButton) scene.lookup("#about-nav")).fire();
                double width = window.getWidth();
                window.setWidth(width - 20);
                assertEquals(width - 20, window.getWidth(), 1);
                return null;
            });
            pendingRequest.get().countDown();
            pendingRequest.set(null);
            await(() -> ((Label) scene.lookup("#connectionStatus")).getText().equals("API disponible"));

            responseBody.set("{}");
            runOnFxThread(() -> { ((Button) scene.lookup("#refreshConnection")).fire(); return null; });
            await(() -> textOf(scene, "#connectionStatus").equals("Error de API"));
            assertEquals("Respuesta de salud inválida", runOnFxThread(() -> textOf(scene, "#connectionDetail")));
            server.stop(0);
            runOnFxThread(() -> { ((Button) scene.lookup("#refreshConnection")).fire(); return null; });
            await(() -> ((Label) scene.lookup("#connectionStatus")).getText().equals("API desconectada"));
            runOnFxThread(() -> {
                assertEquals("No se pudo conectar.", ((Label) scene.lookup("#connectionDetail")).getText());
                assertEquals("Comprueba la conexión.", ((Label) scene.lookup("#connectionSecondary")).getText());
                assertEquals(panelHeight, scene.lookup(".connection-panel").getBoundsInParent().getHeight(), 1);
                return null;
            });
        } finally {
            runOnFxThread(() -> { app.stop(); window.close(); return null; });
            server.stop(0);
            restoreProperty("anuario.api.base-url", oldBase);
            restoreProperty("anuario.api.settings", oldSettings);
            restoreProperty("anuario.students.store", oldStore);
        }
    }

    private static String healthyHealth() {
        return "{\"estado\":\"disponible\",\"version\":\"0.1.0\",\"entorno\":\"test\","
                + "\"marca_tiempo\":\"2026-12-02T10:00:00Z\",\"servicios\":["
                + "{\"nombre\":\"postgresql\",\"estado\":\"disponible\",\"detalle\":null,\"latencia_ms\":1},"
                + "{\"nombre\":\"basex\",\"estado\":\"disponible\",\"detalle\":null,\"latencia_ms\":1}]}";
    }

    private static String degradedHealth() {
        return healthyHealth().replaceFirst("\\\"estado\\\":\\\"disponible\\\"",
                        "\\\"estado\\\":\\\"degradado\\\"")
                .replaceFirst("\\\"nombre\\\":\\\"postgresql\\\",\\\"estado\\\":\\\"disponible\\\"",
                        "\\\"nombre\\\":\\\"postgresql\\\",\\\"estado\\\":\\\"no_disponible\\\"");
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) System.clearProperty(key); else System.setProperty(key, value);
    }

    private static void sendKey(javafx.scene.Node node, KeyCode code) {
        javafx.event.Event.fireEvent(node, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                "", "", code, false, false, false, false));
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    void opensTheRealWindowAndNavigatesWithoutReplacingItsShell() throws Exception {
        var app = new AnuarioApp();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            stage.setAlwaysOnTop(true);
            app.start(stage);
            return stage;
        });
        try {
            await(() -> !window.getScene().lookup("#refreshConnection").isDisabled());
            assertSidebarNavigation(window);
            assertWindowGestures(window);
            assertCaptionControls(window);
            runOnFxThread(() -> {
                ((ToggleButton) window.getScene().lookup("#settings-nav")).fire();
                window.getScene().lookup(".text-field").requestFocus();
                return null;
            });
            assertFullScreenRoundTrip(window, KeyCode.F11);
            runOnFxThread(() -> {
                assertTrue(((ToggleButton) window.getScene().lookup("#settings-nav")).isSelected());
                ((ToggleButton) window.getScene().lookup("#home-nav")).fire();
                return null;
            });
            runOnFxThread(() -> {
                Scene scene = window.getScene();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                ScrollPane viewport = (ScrollPane) scene.lookup("#viewport");
                var home = viewport.getContent();
                ToggleButton homeLink = (ToggleButton) scene.lookup("#home-nav");
                ToggleButton studentsLink = (ToggleButton) scene.lookup("#students-nav");
                assertTrue(window.isShowing());
                assertEquals(StageStyle.UNDECORATED, window.getStyle());
                assertEquals(7, window.getIcons().size());
                assertTrue(window.getIcons().stream().allMatch(icon -> !icon.isError()
                        && icon.getPixelReader().getColor(0, 0).getOpacity() == 0));
                var bar = (Region) scene.lookup(".window-title-bar");
                assertEquals(Color.web("#5A4438"), bar.getBackground().getFills().getFirst().getFill());
                assertFullText((Label) scene.lookup(".window-title"));
                assertEquals("Anuario Digital — Principal", window.getTitle());
                var logo = (ImageView) scene.lookup("#brandLogo");
                assertTrue(!logo.getImage().isError() && logo.isPreserveRatio());
                assertTrue(logo.getImage().getUrl().endsWith("/images/logos/logo-con-nombre.png"));
                assertTrue(homeLink.isSelected());
                Button studentsCard = (Button) scene.lookup("#students-shortcut");
                assertTrue(studentsCard.isFocusTraversable());
                assertEquals("Comunidad educativa", studentsCard.getAccessibleText());
                studentsCard.requestFocus();
                assertSame(studentsCard, scene.getFocusOwner());
                assertTrue(studentsCard.getWidth() > 0);
                assertBackground(scene);
                var syncCard = scene.lookup("#sync-shortcut");
                assertTrue(syncCard.localToScene(syncCard.getBoundsInLocal()).getMaxY() <= scene.getHeight());

                saveSnapshot(scene, "dashboard.png");
                studentsCard.fire();
                assertEquals("Anuario Digital — Comunidad educativa", window.getTitle());
                assertEquals(window.getTitle(), ((Label) scene.lookup(".window-title")).getText());
                assertTrue(studentsLink.isSelected());
                assertStableSelection(scene, studentsLink);
                assertTrue(scene.lookup("#students").isVisible());
                assertTrue(!viewport.isManaged());
                for (String section : new String[]{"media", "reports", "sync", "settings", "about"}) {
                    ToggleButton link = (ToggleButton) scene.lookup("#" + section + "-nav");
                    link.fire();
                    assertTrue(link.isSelected());
                    sendKey(homeLink, KeyCode.ENTER);
                    assertTrue(homeLink.isSelected());
                    sendKey(link, KeyCode.ENTER);
                    assertTrue(link.isSelected());
                    assertSame(homeLink, scene.lookup("#home-nav"));
                }
                homeLink.fire();
                assertSame(home, viewport.getContent());
                return null;
            });
            resizeContent(window, 640, 480);
            runOnFxThread(() -> {
                Scene compact = window.getScene();
                var viewport = (ScrollPane) compact.lookup("#viewport");
                assertGrid(compact, 1);
                saveSnapshot(compact, "dashboard-compact.png");
                assertFullText((Label) compact.lookup(".brand-title"));
                var refresh = compact.lookup("#refreshConnection");
                assertTrue(refresh.localToScene(refresh.getLayoutBounds()).getMaxY() <= compact.getHeight());
                assertTrue(viewport.getContent().getLayoutBounds().getHeight() > viewport.getViewportBounds().getHeight());
                assertStableSidebar(compact);
                var main = (Region) compact.lookup("#mainArea");
                var background = compact.lookup("#mainBackground");
                var backgroundBounds = background.getBoundsInParent();
                viewport.setVvalue(1);
                compact.getRoot().layout();
                var sync = compact.lookup("#sync-shortcut");
                assertTrue(sync.localToScene(sync.getBoundsInLocal()).getMaxY() <= compact.getHeight());
                assertSame(main, background.getParent());
                assertEquals(backgroundBounds, background.getBoundsInParent());
                viewport.setVvalue(0);
                return null;
            });
            resizeContent(window, 1024, 516);
            runOnFxThread(() -> {
                assertSidebarFits(window.getScene());
                return null;
            });
            for (int[] resolution : new int[][]{
                    {640, 480}, {800, 600}, {1024, 768}, {1280, 720}, {1366, 768}, {1920, 1080}}) {
                resizeContent(window, resolution[0], resolution[1]);
                runOnFxThread(() -> {
                    saveSnapshot(window.getScene(), "dashboard-" + resolution[0] + "x" + resolution[1] + ".png");
                    assertDashboardAt(window.getScene(), resolution[0] == 640 ? 1 : 2);
                    return null;
                });
            }
            var monitor = runOnFxThread(() -> Screen.getScreensForRectangle(window.getX(), window.getY(),
                    window.getWidth(), window.getHeight()).getFirst().getVisualBounds());
            var restoredWidth = runOnFxThread(() -> Math.min(window.getWidth(), monitor.getWidth()));
            runOnFxThread(() -> {
                Button maximize = (Button) window.getScene().lookup("#maximize");
                maximize.requestFocus();
                assertSame(maximize, window.getScene().getFocusOwner());
                maximize.fire();
                assertEquals("Restaurar", maximize.getAccessibleText());
                return null;
            });
            await(() -> Math.abs(window.getScene().getWidth() - monitor.getWidth()) < 1
                    && Math.abs(window.getScene().getHeight() - monitor.getHeight()) < 1);
            assertFullScreenRoundTrip(window, KeyCode.ESCAPE);
            runOnFxThread(() -> {
                assertDashboardFillsWindow(window.getScene());
                assertEquals("Restaurar", window.getScene().lookup("#maximize").getAccessibleText());
                System.out.printf("Monitores detectados: %d. Escala de salida: %.2f × %.2f%n",
                        Screen.getScreens().size(), window.getOutputScaleX(), window.getOutputScaleY());
                saveSnapshot(window.getScene(), "dashboard-maximized.png");
                ((Button) window.getScene().lookup("#maximize")).fire();
                return null;
            });
            await(() -> Math.abs(window.getScene().getWidth() - restoredWidth) < 1);
            for (int width : new int[]{760, 725, 712, 708, 700, 675, 660, 708, 760}) {
                resizeContent(window, width, 550);
                runOnFxThread(() -> {
                    assertDashboardAt(window.getScene(), width < 710 ? 1 : 2);
                    return null;
                });
            }
            runOnFxThread(() -> {
                for (int[] resolution : new int[][]{{2560, 1440}, {3840, 2160}}) {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                    var scene = new Scene(root, resolution[0], resolution[1]);
                    ResponsiveLayout.configureScene(scene);
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertEquals(resolution[0], scene.getWidth());
                    assertEquals(resolution[1], scene.getHeight());
                    assertDashboardAt(scene, 2);
                    saveSnapshot(scene, "dashboard-logical-" + resolution[0] + "x" + resolution[1] + ".png");
                }
                return null;
            });
            runOnFxThread(() -> {
                ((Button) window.getScene().lookup("#minimize")).fire();
                assertTrue(window.isIconified());
                window.setIconified(false);
                window.setOnCloseRequest(WindowEvent::consume);
                ((Button) window.getScene().lookup("#close")).fire();
                assertTrue(window.isShowing());
                window.setOnCloseRequest(null);
                ((Button) window.getScene().lookup("#close")).fire();
                assertTrue(!window.isShowing());
                return null;
            });
        } finally {
            runOnFxThread(() -> {
                window.close();
                app.stop();
                return null;
            });
        }
    }

    @Test
    void adaptsCommunityEditorAndReportsToTheWindow(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        var store = temporary.resolve("demo.json");
        java.nio.file.Files.writeString(store, """
                [{"id":"a1300000-0000-4000-8000-000000000101",
                  "nombre":"Albus Percival Wulfric Brian Dumbledore","casa":"GRYFFINDOR",
                  "rol":"Director","especie":"Humano","nacimiento":"Agosto de 1881",
                  "nacionalidad":"Británica"},
                 {"id":"a1300000-0000-4000-8000-000000000111","nombre":"Remus Lupin",
                  "casa":"GRYFFINDOR","rol":"Profesor","especie":"Human (werewolf)"}]
                """);
        String oldDemo = System.setProperty("anuario.students.demo", "true");
        String oldStore = System.setProperty("anuario.students.store", store.toString());
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var stage = new Stage();
                app.start(stage);
                ((ToggleButton) stage.getScene().lookup("#students-nav")).fire();
                return stage;
            });
            var stage = window;
            var scene = window.getScene();
            var monitor = runOnFxThread(Screen::getPrimary);
            var available = monitor.getVisualBounds();
            System.out.printf(java.util.Locale.ROOT, "Área útil %.0f × %.0f, escala JavaFX %.2f × %.2f%n",
                    available.getWidth(), available.getHeight(), monitor.getOutputScaleX(), monitor.getOutputScaleY());
            assertEquals(Math.min(1000, available.getWidth()), runOnFxThread(stage::getMinWidth), 1);
            assertEquals(Math.min(720, available.getHeight()), runOnFxThread(stage::getMinHeight), 1);
            await(() -> resultCount(scene).equals("1–10 de 51 resultados"));
            java.nio.file.Files.createDirectories(Path.of("target/ui-responsive"));
            var sizes = new int[][]{{(int) stage.getMinWidth(), (int) stage.getMinHeight()},
                    {1024, 768}, {1280, 800}, {1366, 768}, {1600, 900}, {1920, 1080}};
            for (var size : sizes) {
                if (size[0] > available.getWidth() || size[1] > available.getHeight()) continue;
                runOnFxThread(() -> { stage.setWidth(size[0]); stage.setHeight(size[1]); return null; });
                await(() -> Math.abs(scene.getWidth() - size[0]) < 2 && Math.abs(scene.getHeight() - size[1]) < 2);
                var suffix = size[0] + "x" + size[1] + ".png";
                runOnFxThread(() -> {
                    var table = (TableView<?>) scene.lookup("#table");
                    assertStudentLayout(scene, table);
                    assertTrue(table.getColumns().getFirst().getWidth() > table.getColumns().get(1).getWidth());
                    assertTrue(table.lookupAll(".house-label").stream().filter(Label.class::isInstance)
                            .map(Label.class::cast).anyMatch(badge -> badge.getText().equals("Gryffindor")
                                    && badge.getWidth() + 1 >= badge.prefWidth(-1)));
                    assertTrue(table.lookupAll(".students-name").stream().filter(Label.class::isInstance)
                            .map(Label.class::cast).anyMatch(label -> label.getText().contains("Dumbledore")));
                    saveSnapshot(scene, "ui-responsive/comunidad-" + suffix);
                    studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                            .filter(button -> "Editar miembro".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
                    return null;
                });
                await(() -> scene.lookup("#memberFieldGrid") instanceof GridPane grid
                        && grid.getColumnConstraints().size() == 2);
                runOnFxThread(() -> {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    var grid = (GridPane) scene.lookup("#memberFieldGrid");
                    assertEquals(2, grid.getColumnConstraints().size());
                    assertTrue(scene.lookup("#studentGender") instanceof ComboBox<?>);
                    var description = (javafx.scene.control.TextArea) scene.lookup("#studentDescription");
                    assertTrue(description.isWrapText());
                    assertEquals(Color.web("#F7EFE4"), description.getBackground().getFills().getFirst().getFill());
                var editorSurface = (Region) description.lookup(".content");
                assertEquals(Color.web("#F7EFE4"), editorSurface.getBackground().getFills().getFirst().getFill());
                    var save = scene.lookup("#saveStudent");
                    var cancel = scene.lookup("#cancelStudent");
                    assertTrue(save.localToScene(save.getBoundsInLocal()).getMaxY() <= scene.getHeight());
                    assertTrue(save.localToScene(save.getBoundsInLocal()).getMinX()
                            - cancel.localToScene(cancel.getBoundsInLocal()).getMaxX() < 30);
                    saveSnapshot(scene, "ui-responsive/editar-" + suffix);
                    fire(scene, "#cancelStudent");
                    ((ToggleButton) scene.lookup("#reports-nav")).fire();
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertTrue(scene.lookup("#emptyPreview").isVisible());
                    assertReportsColumns(scene);
                    saveSnapshot(scene, "ui-responsive/informes-" + suffix);
                    ((ToggleButton) scene.lookup("#students-nav")).fire();
                    return null;
                });
            }
            resizeContent(stage, 1000, 682);
            runOnFxThread(() -> { ((TextField) scene.lookup("#search")).setText("Remus Lupin"); return null; });
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                assertTrue(table.lookupAll(".species-value").stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).anyMatch(label -> label.getText().equals("Hombre lobo")
                                && label.getWidth() + 1 >= label.prefWidth(-1)));
                ((TextField) scene.lookup("#search")).setText("Minerva McGonagall");
                return null;
            });
            await(() -> ((TableView<?>) scene.lookup("#table")).getItems().stream()
                    .anyMatch(item -> item instanceof CharacterProfile profile && profile.nombre().equals("Minerva McGonagall")));
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                assertTrue(table.lookupAll(".role-value").stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).anyMatch(label -> label.getText().equals("Subdirector")
                                && !label.isWrapText() && label.getWidth() + 1 >= label.prefWidth(-1)));
                ((TextField) scene.lookup("#search")).clear();
                return null;
            });
            await(() -> resultCount(scene).equals("1–10 de 51 resultados"));
            resizeContent(stage, 760, 500);
            runOnFxThread(() -> {
                var table = (TableView<?>) scene.lookup("#table");
                studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                        .filter(button -> "Editar miembro".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertEquals(1, ((GridPane) scene.lookup("#memberFieldGrid")).getColumnConstraints().size());
                saveSnapshot(scene, "ui-responsive/editar-compacto.png");
                fire(scene, "#cancelStudent");
                fire(scene, "#maximize");
                return null;
            });
            await(() -> "Restaurar".equals(scene.lookup("#maximize").getAccessibleText()));
            runOnFxThread(() -> {
                captureResponsiveSections(scene, "maximizado");
                javafx.event.Event.fireEvent(scene.getRoot(), new javafx.scene.input.KeyEvent(
                        javafx.scene.input.KeyEvent.KEY_RELEASED, "", "", KeyCode.F11, false, false, false, false));
                return null;
            });
            await(() -> stage.isFullScreen() && !scene.lookup("#bar").isVisible());
            runOnFxThread(() -> {
                captureResponsiveSections(scene, "pantalla-completa");
                sendKey(scene.getRoot(), KeyCode.ESCAPE);
                return null;
            });
            await(() -> !stage.isFullScreen());
        } finally {
            var stage = window;
            runOnFxThread(() -> {
                if (stage != null) stage.close();
                app.stop();
                return null;
            });
            restoreProperty("anuario.students.demo", oldDemo);
            restoreProperty("anuario.students.store", oldStore);
        }
    }

    private void captureResponsiveSections(Scene scene, String state) throws Exception {
        var table = (TableView<?>) scene.lookup("#table");
        assertStudentLayout(scene, table);
        saveSnapshot(scene, "ui-responsive/comunidad-" + state + ".png");
        studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                .filter(button -> "Editar miembro".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertTrue(scene.lookup("#saveStudent").isVisible());
        saveSnapshot(scene, "ui-responsive/editar-" + state + ".png");
        fire(scene, "#cancelStudent");
        ((ToggleButton) scene.lookup("#reports-nav")).fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertTrue(scene.lookup("#emptyPreview").isVisible());
        assertReportsColumns(scene);
        saveSnapshot(scene, "ui-responsive/informes-" + state + ".png");
        ((ToggleButton) scene.lookup("#students-nav")).fire();
    }

    private void assertReportsColumns(Scene scene) {
        var reports = (Parent) scene.lookup("#reports");
        var configuration = (ScrollPane) reports.lookup("#configuration");
        var options = (Region) reports.lookup("#options");
        var previewPanel = reports.lookup(".reports-preview-panel");
        var left = configuration.localToScene(configuration.getBoundsInLocal());
        var right = previewPanel.localToScene(previewPanel.getBoundsInLocal());
        assertEquals(left.getMinY(), right.getMinY(), 2);
        assertTrue(left.getMaxX() < right.getMinX());
        assertTrue(right.getWidth() > 1.5 * left.getWidth());
        assertTrue(left.getWidth() <= 440 * ResponsiveLayout.scale(reports).get() + 1);
        assertTrue(options.getHeight() <= configuration.getViewportBounds().getHeight() + 1);
        assertTrue(configuration.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance)
                .map(ScrollBar.class::cast).noneMatch(bar -> bar.isVisible() && bar.getOrientation() == Orientation.HORIZONTAL));
        assertTrue(!reports.lookup("#returnFromReports").isVisible());
    }

    @Test
    void opensReportsInTheShellWithTheCurrentFiltersAndSelectedDetail(
            @org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        String oldDemo = System.setProperty("anuario.students.demo", "true");
        String oldStore = System.setProperty("anuario.students.store", temporary.resolve("demo.json").toString());
        var app = new AnuarioApp();
        Stage window = null;
        try {
            window = runOnFxThread(() -> {
                var stage = new Stage();
                app.start(stage);
                ((ToggleButton) stage.getScene().lookup("#students-nav")).fire();
                return stage;
            });
            resizeContent(window, 1060, 740);
            Scene scene = window.getScene();
            await(() -> resultCount(scene).equals("1–10 de 50 resultados"));
            runOnFxThread(() -> {
                ((ToggleButton) scene.lookup("#reports-nav")).fire();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertTrue(scene.lookup("#reports").isVisible());
                assertTrue(scene.lookup("#reports #demoLabel").isVisible());
                assertTrue(scene.lookup("#reports #individual").isDisabled());
                fire(scene, "#reports #listing");
                fire(scene, "#reports #cancel");
                return null;
            });
            await(() -> textOf(scene, "#reports #status").contains("cancelada"));
            runOnFxThread(() -> { fire(scene, "#reports #listing"); return null; });
            await(() -> scene.lookup("#reports #preview").isVisible());
            assertTrue(runOnFxThread(() -> textOf(scene, "#reports #pageNumber").contains("Página 1 de")));
            runOnFxThread(() -> { fire(scene, "#reports #next"); return null; });
            await(() -> textOf(scene, "#reports #pageNumber").contains("Página 2 de"));
            runOnFxThread(() -> {
                fire(scene, "#reports #larger");
                assertTrue(textOf(scene, "#reports #pageNumber").contains("125 %"));
                return null;
            });
            await(() -> hasStyledReportScrollbar(scene.lookup("#reports #preview")));
            runOnFxThread(() -> {
                fire(scene, "#reports #fit");
                assertTrue(textOf(scene, "#reports #pageNumber").contains("Ajustado"));
                fire(scene, "#reports #closePreview");
                assertTrue(!scene.lookup("#reports #preview").isVisible());
                assertTrue(!scene.lookup("#returnFromReports").isVisible());
                ((ToggleButton) scene.lookup("#students-nav")).fire();
                ((TextField) scene.lookup("#search")).setText("Harry Potter");
                return null;
            });
            await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
            runOnFxThread(() -> {
                @SuppressWarnings("unchecked")
                var table = (TableView<CharacterProfile>) scene.lookup("#table");
                studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                        .filter(button -> "Consultar ficha".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
                return null;
            });
            await(() -> scene.lookup("#detailTabs").isVisible());
            runOnFxThread(() -> { fire(scene, "#report"); return null; });
            await(() -> scene.lookup("#reports #preview").isVisible());
            resizeContent(window, 680, 500);
            runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var workspace = (javafx.scene.layout.BorderPane) scene.lookup("#reports #workspace");
                var configuration = (ScrollPane) scene.lookup("#reports #configuration");
                var preview = (ScrollPane) scene.lookup("#reports #preview");
                assertEquals(configuration, workspace.getTop(), "Ancho de Informes " + workspace.getWidth());
                assertTrue(hasStyledReportScrollbar(configuration), "Configuración " + configuration.getHeight()
                        + " con un contenido de " + ((Region) configuration.getContent()).getHeight());
                assertTrue(preview.getHeight() > 100, "Alto de la vista previa " + preview.getHeight());
                return null;
            });
            resizeContent(window, 1380, 775);
            runOnFxThread(() -> {
                assertTrue(textOf(scene, "#reports #filters").contains("Harry Potter"));
                assertTrue(textOf(scene, "#reports #selected").contains("Harry Potter"));
                assertTrue(!scene.lookup("#reports #export").isDisabled());
                var paper = scene.lookup("#reports #preview");
                var options = scene.lookup("#reports #options");
                assertTrue(paper.localToScene(paper.getBoundsInLocal()).getMinX()
                        > options.localToScene(options.getBoundsInLocal()).getMinX());
                if (System.getProperty("anuario.reports.examples") != null) {
                    var examples = java.nio.file.Files.createDirectories(Path.of(System.getProperty("anuario.reports.examples")));
                    saveImage(scene.snapshot(null), examples.resolve("vista-previa-javafx.png"));
                }
                fire(scene, "#returnFromReports");
                assertTrue(scene.lookup("#detailTabs").isVisible());
                return null;
            });
            assertTrue(java.nio.file.Files.notExists(temporary.resolve("demo.json")));
        } finally {
            var stage = window;
            runOnFxThread(() -> {
                if (stage != null) stage.close();
                app.stop();
                return null;
            });
            restoreProperty("anuario.students.demo", oldDemo);
            restoreProperty("anuario.students.store", oldStore);
        }
    }

    @Test
    void selectsReportAndSearchesForAMemberWithoutOpeningCommunity(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        java.nio.file.Files.createDirectories(Path.of("target/ui-responsive"));
        var loader = new FXMLLoader(ReportsController.class.getResource("fxml/reports.fxml"), Texts.bundle());
        Stage window = runOnFxThread(() -> {
            var view = loader.<Parent>load();
            var stage = new Stage();
            var scene = new Scene(new ConfirmationDialog(view), 900, 680);
            ResponsiveLayout.configureScene(scene);
            stage.setScene(scene);
            stage.show();
            var repository = new es.legadoescamado.anuario.characters.MockCharacterRepository(temporary.resolve("demo.json"));
            loader.<ReportsController>getController().open(repository,
                    new CharacterRepository.Query("", null, 0, 10, List.of()), null, true, null);
            ((ToggleButton) scene.lookup("#individualType")).fire();
            ((ToggleButton) scene.lookup("#individualType")).fire();
            assertTrue(scene.lookup("#individualOptions").isVisible());
            assertTrue(scene.lookup("#individual").isDisabled());
            fire(scene, "#searchPerson");
            return stage;
        });
        try {
            var scene = window.getScene();
            await(() -> textOf(scene, "#personCount").contains("1–30"));
            runOnFxThread(() -> {
                var picker = (ComboBox<?>) scene.lookup("#personResults");
                picker.show();
                return null;
            });
            await(() -> {
                var picker = (ComboBox<?>) scene.lookup("#personResults");
                var skin = (javafx.scene.control.skin.ComboBoxListViewSkin<?>) picker.getSkin();
                var popup = (Region) skin.getPopupContent();
                return hasStyledReportScrollbar(popup);
            });
            double originalWidth = runOnFxThread(window::getWidth);
            runOnFxThread(() -> {
                window.setWidth(originalWidth + 120);
                return null;
            });
            await(() -> window.getWidth() > originalWidth + 100);
            runOnFxThread(() -> {
                var picker = (ComboBox<?>) scene.lookup("#personResults");
                var skin = (ComboBoxListViewSkin<?>) picker.getSkin();
                var popup = (Region) skin.getPopupContent();
                assertTrue(picker.isShowing());
                assertFalse(popup.prefWidthProperty().isBound());
                assertEquals(picker.getWidth(), popup.getWidth(), 2);
                saveSnapshot(skin.getPopupContent().getScene(), "ui-responsive/informes-desplegable.png");
                picker.hide();
                fire(scene, "#personNext");
                return null;
            });
            await(() -> textOf(scene, "#personCount").contains("31–50"));
            runOnFxThread(() -> {
                fire(scene, "#personPrevious");
                return null;
            });
            await(() -> textOf(scene, "#personCount").contains("1–30"));
            runOnFxThread(() -> {
                ((TextField) scene.lookup("#personName")).setText("Harry Potter");
                fire(scene, "#searchPerson");
                return null;
            });
            await(() -> !scene.lookup("#individual").isDisabled());
            runOnFxThread(() -> {
                assertTrue(textOf(scene, "#selected").contains("Harry Potter"));
                fire(scene, "#individual");
                return null;
            });
            await(() -> scene.lookup("#preview").isVisible());
            runOnFxThread(() -> {
                var paper = (javafx.scene.image.ImageView) scene.lookup("#pageImage");
                assertEquals("A4 vertical", textOf(scene, "#format"));
                assertTrue(paper.getBoundsInLocal().getHeight() > paper.getBoundsInLocal().getWidth());
                assertReportPageFits(scene);
                saveSnapshot(scene, "ui-responsive/informes-ficha-pdf.png");
                loader.<ReportsController>getController().exportTo(temporary.resolve("ficha"));
                return null;
            });
            await(() -> textOf(scene, "#status").contains("PDF exportado"));
            try (var pdf = org.apache.pdfbox.Loader.loadPDF(temporary.resolve("ficha.pdf").toFile())) {
                assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).contains("Harry Potter"));
            }
            runOnFxThread(() -> {
                fire(scene, "#closePreview");
                ((ToggleButton) scene.lookup("#listingType")).fire();
                assertTrue(scene.lookup("#listingOptions").isVisible());
                var species = (ComboBox<?>) scene.lookup("#speciesFilter");
                species.show();
                return null;
            });
            await(() -> {
                var species = (ComboBox<?>) scene.lookup("#speciesFilter");
                var skin = (javafx.scene.control.skin.ComboBoxListViewSkin<?>) species.getSkin();
                return hasStyledReportScrollbar(skin.getPopupContent());
            });
            runOnFxThread(() -> {
                var species = (ComboBox<?>) scene.lookup("#speciesFilter");
                species.hide();
                ((TextField) scene.lookup("#listingName")).setText("Hermione");
                assertTrue(textOf(scene, "#filters").contains("Hermione"));
                species.getSelectionModel().select(1);
                assertTrue(textOf(scene, "#filters").contains("Especie:"));
                fire(scene, "#resetFilters");
                assertEquals("", ((TextField) scene.lookup("#listingName")).getText());
                ((TextField) scene.lookup("#listingName")).setText("Hermione");
                fire(scene, "#listing");
                return null;
            });
            await(() -> scene.lookup("#preview").isVisible());
            runOnFxThread(() -> {
                var paper = (javafx.scene.image.ImageView) scene.lookup("#pageImage");
                assertEquals("A4 horizontal", textOf(scene, "#format"));
                assertTrue(paper.getBoundsInLocal().getWidth() > paper.getBoundsInLocal().getHeight());
                assertReportPageFits(scene);
                saveSnapshot(scene, "ui-responsive/informes-listado-pdf.png");
                ((TextField) scene.lookup("#listingName")).setText("Otro nombre");
                assertTrue(!scene.lookup("#export").isVisible() && scene.lookup("#emptyPreview").isVisible());
                return null;
            });
        } finally {
            runOnFxThread(() -> {
                loader.<ReportsController>getController().deactivate();
                window.close();
                return null;
            });
        }
    }

    private void assertReportPageFits(Scene scene) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        var viewport = scene.lookup("#preview .viewport");
        var paper = scene.lookup("#pageImage");
        var area = viewport.localToScene(viewport.getBoundsInLocal());
        var page = paper.localToScene(paper.getLayoutBounds());
        assertEquals(area.getCenterX(), page.getCenterX(), 2);
        assertEquals(area.getCenterY(), page.getCenterY(), 2);
        assertTrue(area.contains(page));
        assertTrue(scene.lookup("#preview").lookupAll(".scroll-bar").stream()
                .noneMatch(bar -> bar instanceof ScrollBar && bar.isVisible()));
    }

    private boolean hasStyledReportScrollbar(javafx.scene.Node container) {
        return container.lookupAll(".scroll-bar").stream()
                .filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                .anyMatch(bar -> bar.isVisible() && bar.getBackground() != null
                        && Color.web("#F7EFE4").equals(bar.getBackground().getFills().getFirst().getFill()));
    }

    @Test
    void asksBeforeOverwritingThePdfFromThePreview(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        var file = temporary.resolve("informe.pdf");
        java.nio.file.Files.writeString(file, "Original");
        var loader = new FXMLLoader(ReportsController.class.getResource("fxml/reports.fxml"), Texts.bundle());
        Stage window = runOnFxThread(() -> {
            var view = loader.<Parent>load();
            var stage = new Stage();
            var scene = new Scene(new ConfirmationDialog(view), 710, 485);
            ResponsiveLayout.configureScene(scene);
            stage.setScene(scene);
            stage.show();
            var repository = new es.legadoescamado.anuario.characters.MockCharacterRepository(temporary.resolve("demo.json"));
            var filters = new CharacterRepository.Query("Harry Potter", null, null, 0, 10, List.of());
            loader.<ReportsController>getController().open(repository, filters, null, true, () -> {});
            fire(stage.getScene(), "#listing");
            return stage;
        });
        try {
            var scene = window.getScene();
            ReportsController controller = loader.getController();
            await(() -> scene.lookup("#preview").isVisible());
            runOnFxThread(() -> {
                controller.exportTo(temporary.resolve("informe"));
                assertTrue(scene.lookup("#confirmationOverlay").isVisible());
                fire(scene, "#cancelConfirmation");
                return null;
            });
            assertEquals("Original", java.nio.file.Files.readString(file));
            runOnFxThread(() -> {
                controller.exportTo(file);
                fire(scene, "#confirmOperation");
                return null;
            });
            await(() -> textOf(scene, "#status").contains("PDF exportado"));
            try (var pdf = org.apache.pdfbox.Loader.loadPDF(file.toFile())) {
                assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).contains("Harry Potter"));
            }
        } finally {
            runOnFxThread(() -> {
                loader.<ReportsController>getController().deactivate();
                window.close();
                return null;
            });
        }
    }

    @Test
    void opensStudentsFromTheCardAndMenuAndRunsTheListing() throws Exception {
        var app = new AnuarioApp();
        var window = runOnFxThread(() -> {
            var stage = new Stage();
            app.start(stage);
            ((Button) stage.getScene().lookup("#students-shortcut")).fire();
            assertTrue(((ToggleButton) stage.getScene().lookup("#students-nav")).isSelected());
            assertEquals("Anuario Digital — Comunidad educativa", stage.getTitle());
            ((ToggleButton) stage.getScene().lookup("#home-nav")).fire();
            stage.toFront();
            stage.requestFocus();
            return stage;
        });
        try {
            await(window::isFocused);
            assertStudentListing(window);
            assertRealModeDoesNotUseDemo();
        } finally {
            runOnFxThread(() -> {
                window.close();
                app.stop();
                return null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    private void assertStudentListing(Stage window) throws Exception {
        resizeContent(window, 1060, 740);
        Scene scene = window.getScene();
        var table = runOnFxThread(() -> {
            ((ToggleButton) scene.lookup("#students-nav")).fire();
            assertTrue(((ToggleButton) scene.lookup("#students-nav")).isSelected());
            return (TableView<CharacterProfile>) scene.lookup("#table");
        });
        await(() -> resultCount(scene).equals("1–10 de 50 resultados"));
        runOnFxThread(() -> {
            ((ComboBox<String>) scene.lookup("#roleFilter")).setValue("Director");
            return null;
        });
        await(() -> resultCount(scene).equals("1–1 de 1 resultado")
                && table.getItems().getFirst().nombre().equals("Albus Dumbledore"));
        runOnFxThread(() -> {
            ((ComboBox<String>) scene.lookup("#roleFilter")).setValue("Estudiante");
            return null;
        });
        await(() -> resultCount(scene).equals("1–10 de 40 resultados"));
        runOnFxThread(() -> {
            assertEquals(10, table.getItems().size());
            assertEquals("Modo demostración — Datos locales de prueba", ((Label) scene.lookup("#demoNotice")).getText());
            assertEquals("Anthony Goldstein", table.getItems().getFirst().nombre());
            assertTrue(table.getItems().getFirst().fotografia() == null);
            saveSnapshot(scene, "alumnado.png");
            assertTrue(!table.lookupAll(".students-avatar").isEmpty());
            return null;
        });
        assertStudentSelection(window, table);
        runOnFxThread(() -> {
            ((Button) scene.lookup("#next")).fire();
            return null;
        });
        await(() -> resultCount(scene).equals("11–20 de 40 resultados"));
        runOnFxThread(() -> {
            assertTrue(table.getSelectionModel().isEmpty());
            ((Button) scene.lookup("#previous")).fire();
            return null;
        });
        await(() -> resultCount(scene).equals("1–10 de 40 resultados"));
        runOnFxThread(() -> {
            ((ComboBox<Integer>) scene.lookup("#page")).setValue(4);
            return null;
        });
        await(() -> resultCount(scene).equals("31–40 de 40 resultados"));
        runOnFxThread(() -> {
            studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                    .filter(button -> "Consultar ficha".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
            return null;
        });
        await(() -> scene.lookup("#detailTabs").isVisible());
        runOnFxThread(() -> {
            ((Button) scene.lookup("#back")).fire();
            assertEquals(4, ((ComboBox<?>) scene.lookup("#page")).getValue());
            assertEquals("31–40 de 40 resultados", resultCount(scene));
            return null;
        });
        runOnFxThread(() -> {
            var nameColumn = table.getColumns().getFirst();
            nameColumn.setSortType(TableColumn.SortType.DESCENDING);
            table.getSortOrder().setAll(java.util.List.of(nameColumn));
            return null;
        });
        await(() -> resultCount(scene).equals("1–10 de 40 resultados")
                && table.getItems().getFirst().nombre().equals("Zacharias Smith"));
        runOnFxThread(() -> {
            ((TextField) scene.lookup("#search")).setText("POTTER");
            return null;
        });
        await(() -> resultCount(scene).equals("1–1 de 1 resultado")
                && table.getItems().getFirst().nombre().equals("Harry Potter"));
        runOnFxThread(() -> {
            ((TextField) scene.lookup("#search")).setText("NINO QUE VIVIO");
            return null;
        });
        await(() -> resultCount(scene).equals("0 resultados"));
        runOnFxThread(() -> {
            ((TextField) scene.lookup("#search")).setText("POTTER");
            return null;
        });
        await(() -> resultCount(scene).equals("1–1 de 1 resultado")
                && table.getItems().getFirst().nombre().equals("Harry Potter"));
        selectHouse(scene, "Slytherin");
        await(() -> resultCount(scene).equals("0 resultados"));
        selectHouse(scene, "Gryffindor");
        await(() -> resultCount(scene).equals("1–1 de 1 resultado"));
        assertFullStudentDetail(window, table);
        runOnFxThread(() -> {
            ((Button) scene.lookup("#clear")).fire();
            assertTrue(((TextField) scene.lookup("#search")).getText().isEmpty());
            return null;
        });
        await(() -> resultCount(scene).equals("1–10 de 50 resultados"));
        for (var house : MemberEligibility.houses()) {
            selectHouse(scene, house.label());
            await(() -> !table.getItems().isEmpty() && table.getItems().stream()
                    .allMatch(character -> character.house() == house));
        }
        runOnFxThread(() -> { select(scene, "#speciesFilter", SpeciesCatalog.UNSPECIFIED); return null; });
        await(() -> !table.getItems().isEmpty() && table.getItems().stream()
                .allMatch(character -> character.especie() == null));
        runOnFxThread(() -> {
            assertTrue(table.getItems().stream().anyMatch(character -> character.especie() == null));
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(table.lookupAll(".table-cell").stream()
                    .anyMatch(cell -> "No especificada".equals(cell.getAccessibleText())));
            ((Button) scene.lookup("#clear")).fire();
            ((ComboBox<Integer>) scene.lookup("#pageSize")).setValue(5);
            return null;
        });
        await(() -> resultCount(scene).equals("1–5 de 50 resultados"));
        for (int[] size : new int[][]{{800, 600}, {1000, 682}, {1024, 768}, {1280, 720}, {1366, 768}, {1920, 1080}}) {
            resizeContent(window, size[0], size[1]);
            runOnFxThread(() -> {
                assertStudentLayout(scene, table);
                assertSidebarFits(scene);
                saveSnapshot(scene, "alumnado-" + size[0] + "x" + size[1] + ".png");
                return null;
            });
        }
        runOnFxThread(() -> {
            ((Button) scene.lookup("#maximize")).fire();
            return null;
        });
        await(() -> "Restaurar".equals(scene.lookup("#maximize").getAccessibleText()));
        runOnFxThread(() -> {
            assertStudentLayout(scene, table);
            saveSnapshot(scene, "alumnado-maximizado.png");
            ((Button) scene.lookup("#maximize")).fire();
            return null;
        });
        for (int width : new int[]{780, 750, 732, 730, 708, 680, 650, 640}) {
            resizeContent(window, width, 480);
            runOnFxThread(() -> {
                assertStudentLayout(scene, table);
                assertSidebarFits(scene);
                return null;
            });
        }
        resizeContent(window, 640, 480);
        assertStudentScroll(window, table);
        assertStudentPopups(window, table);
        runOnFxThread(() -> {
            saveSnapshot(scene, "alumnado-compacto.png");
            assertStudentLayout(scene, table);
            new Robot().keyType(KeyCode.F11);
            return null;
        });
        await(() -> window.isFullScreen() && !scene.lookup("#bar").isVisible());
        runOnFxThread(() -> {
            assertSame(table, scene.lookup("#table"));
            assertEquals("1–5 de 50 resultados", resultCount(scene));
            assertStudentLayout(scene, table);
            saveSnapshot(scene, "alumnado-pantalla-completa.png");
            ((Button) scene.lookup("#create")).fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(scene.lookup("#studentForm").isVisible());
            ((Button) scene.lookup("#cancelStudent")).fire();
            assertEquals(5, table.getItems().size());
            assertTrue(window.isFullScreen());
            new Robot().keyType(KeyCode.ESCAPE);
            return null;
        });
        await(() -> !window.isFullScreen() && scene.lookup("#bar").isVisible());
        runOnFxThread(() -> {
            ((ToggleButton) scene.lookup("#home-nav")).fire();
            assertTrue(((ToggleButton) scene.lookup("#home-nav")).isSelected());
            assertGrid(scene, 1);
            return null;
        });
    }

    private void assertStudentScroll(Stage window, TableView<?> table) throws Exception {
        var robot = runOnFxThread(Robot::new);
        var vertical = runOnFxThread(() -> {
            window.getScene().getRoot().layout();
            return table.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance)
                    .map(ScrollBar.class::cast)
                    .filter(bar -> bar.getOrientation() == Orientation.VERTICAL && bar.isVisible())
                    .findFirst().orElseThrow();
        });
        var initial = runOnFxThread(vertical::getValue);
        runOnFxThread(() -> {
            robot.mouseMove(table.localToScreen(table.getWidth() / 2, table.getHeight() / 2));
            return null;
        });
        await(table::isHover);
        runOnFxThread(() -> {
            robot.mouseWheel(2);
            return null;
        });
        await(() -> vertical.getValue() > initial);
        runOnFxThread(() -> {
            table.scrollTo(0);
            return null;
        });
    }

    private void assertStudentLayout(Scene scene, TableView<?> table) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertEquals(java.util.List.of("Nombre", "Casa", "Especie", "Rol", "Acciones"),
                table.getColumns().stream().map(TableColumn::getText).toList());
        assertTrue(table.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance)
                .map(ScrollBar.class::cast).noneMatch(bar -> bar.getOrientation() == Orientation.HORIZONTAL
                        && bar.isVisible()));
        var tableBounds = table.localToScene(table.getLayoutBounds());
        var picker = (ComboBox<?>) scene.lookup("#speciesFilter");
        var pickerBounds = picker.localToScene(picker.getLayoutBounds());
        var role = scene.lookup("#roleFilter");
        var roleBounds = role.localToScene(role.getLayoutBounds());
        assertTrue(pickerBounds.getMinX() >= tableBounds.getMinX() && pickerBounds.getMaxX() <= tableBounds.getMaxX());
        assertTrue(!pickerBounds.intersects(roleBounds) && pickerBounds.getMaxY() <= tableBounds.getMinY());
        assertEquals(roleBounds.getHeight(), pickerBounds.getHeight(), 2);
        assertEquals(3, studentRow(table, 0).lookupAll(".button").size());
        for (var button : studentRow(table, 0).lookupAll(".button")) {
            assertTrue(button.localToScene(button.getLayoutBounds()).getMaxX() <= tableBounds.getMaxX());
        }
        for (String selector : new String[]{"#resultCount", "#previous", "#page", "#pageCount", "#next", "#pageSize"}) {
            var node = scene.lookup(selector);
            var bounds = node.localToScene(node.getLayoutBounds());
            assertTrue(bounds.getMinY() >= tableBounds.getMaxY() && bounds.getMaxY() <= scene.getHeight(), selector);
        }
        assertTrue(!scene.lookup("#viewport").isVisible());
    }

    private void assertStudentPopups(Stage window, TableView<?> table) throws Exception {
        Scene scene = window.getScene();
        var robot = runOnFxThread(() -> {
            var area = Screen.getScreensForRectangle(window.getX(), window.getY(), window.getWidth(), window.getHeight())
                    .getFirst().getVisualBounds();
            window.setY(area.getMaxY() - window.getHeight());
            window.toFront();
            window.requestFocus();
            return new Robot();
        });
        await(window::isFocused);
        for (String selector : new String[]{"#page", "#pageSize"}) {
            var combo = runOnFxThread(() -> (ComboBox<?>) scene.lookup(selector));
            runOnFxThread(() -> {
                assertStudentLayout(scene, table);
                assertComboFrame(combo);
                combo.requestFocus();
                if (!"#page".equals(selector)) {
                    robot.mouseMove(combo.localToScreen(combo.getWidth() - 12, combo.getHeight() / 2));
                }
                return null;
            });
            boolean keyboard = "#page".equals(selector);
            await(() -> window.isFocused() && (keyboard ? scene.getFocusOwner() == combo : combo.isHover()));
            runOnFxThread(() -> {
                if (keyboard) {
                    robot.keyType(KeyCode.F4);
                } else {
                    robot.mouseClick(MouseButton.PRIMARY);
                }
                return null;
            });
            await(combo::isShowing, () -> selector + ": foco=" + scene.getFocusOwner() + ", ratón=" + robot.getMousePosition());
            runOnFxThread(() -> {
                var popup = Window.getWindows().stream().filter(PopupWindow.class::isInstance)
                        .map(PopupWindow.class::cast).filter(p -> p.isShowing() && p.getOwnerWindow() == window)
                        .findFirst().orElseThrow();
                var bounds = Screen.getScreensForRectangle(popup.getX(), popup.getY(), popup.getWidth(), popup.getHeight())
                        .getFirst().getVisualBounds();
                assertTrue(popup.getY() >= bounds.getMinY() - 1
                        && popup.getY() + popup.getHeight() <= bounds.getMaxY() + 1);
                assertTrue(popup.getY() < combo.localToScreen(0, 0).getY());
                saveSnapshot(popup.getScene(), "alumnado-desplegable-" + selector.substring(1) + ".png");
                combo.hide();
                return null;
            });
            await(() -> !combo.isShowing() && Window.getWindows().stream()
                    .noneMatch(candidate -> candidate instanceof PopupWindow popup
                            && popup.isShowing() && popup.getOwnerWindow() == window));
        }
        runOnFxThread(() -> {
            var footer = scene.lookup(".students-footer");
            var bounds = footer.localToScreen(footer.getLayoutBounds());
            var capture = robot.getScreenCapture(null, new Rectangle2D(bounds.getMinX(), bounds.getMinY(),
                    bounds.getWidth(), bounds.getHeight()), false);
            System.out.printf("ComboBox, escala de salida %.2f × %.2f%n", window.getOutputScaleX(), window.getOutputScaleY());
            saveImage(capture, "alumnado-bordes-" + Math.round(window.getOutputScaleX() * 100) + ".png");
            return null;
        });
    }

    private void assertComboFrame(ComboBox<?> combo) {
        combo.applyCss();
        var base = combo.getBorder().getStrokes().getFirst();
        var layout = combo.getLayoutBounds();
        assertEquals(1.0, base.getWidths().getLeft());
        assertEquals(Insets.EMPTY, base.getInsets());
        assertTrue(base.getRadii().isUniform());
        assertEquals(5 * ResponsiveLayout.scale(combo).get(), base.getRadii().getTopLeftHorizontalRadius(), 1);
        assertEquals(base.getRadii(), combo.getBackground().getFills().getFirst().getRadii());
        for (String state : new String[]{"hover", "pressed", "focused", "showing", "disabled"}) {
            var pseudoClass = PseudoClass.getPseudoClass(state);
            if (combo.getPseudoClassStates().contains(pseudoClass)) {
                continue;
            }
            combo.pseudoClassStateChanged(pseudoClass, true);
            combo.applyCss();
            var stroke = combo.getBorder().getStrokes().getFirst();
            assertEquals(base.getWidths(), stroke.getWidths(), state);
            assertEquals(base.getInsets(), stroke.getInsets(), state);
            assertEquals(base.getRadii(), stroke.getRadii(), state);
            assertEquals(layout, combo.getLayoutBounds(), state);
            if ("focused".equals(state)) {
                assertEquals(Color.web("#28526C"), stroke.getLeftStroke());
            }
            for (var child : combo.getChildrenUnmodifiable()) {
                if (child instanceof Region region && (child.getStyleClass().contains("list-cell")
                        || child.getStyleClass().contains("arrow-button"))) {
                    assertTrue(region.getBackground() == null || region.getBackground().getFills().stream()
                            .allMatch(fill -> Color.TRANSPARENT.equals(fill.getFill())));
                }
            }
            combo.pseudoClassStateChanged(pseudoClass, false);
        }
        combo.applyCss();
    }

    private void assertStudentSelection(Stage window, TableView<CharacterProfile> table) throws Exception {
        Scene scene = window.getScene();
        var robot = runOnFxThread(Robot::new);
        var first = runOnFxThread(() -> table.getItems().getFirst());
        var second = runOnFxThread(() -> table.getItems().get(1));
        pointAtMember(window, table, first, robot);
        runOnFxThread(() -> {
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        await(() -> first.equals(table.getSelectionModel().getSelectedItem()));
        runOnFxThread(() -> {
            robot.keyType(KeyCode.DOWN);
            return null;
        });
        await(() -> second.equals(table.getSelectionModel().getSelectedItem()));
        pointAtMember(window, table, second, robot);
        runOnFxThread(() -> {
            assertEquals(1, table.getSelectionModel().getSelectedItems().size());
            robot.mouseClick(MouseButton.PRIMARY);
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        await(() -> detailShows(scene, second.nombre()));
        runOnFxThread(() -> {
            assertEquals(second.nombre(), ((Label) scene.lookup("#detailName")).getText());
            saveSnapshot(scene, "alumnado-ficha.png");
            ((Button) scene.lookup("#back")).fire();
            table.scrollTo(first);
            return null;
        });
        for (String label : new String[]{"Editar miembro", "Eliminar miembro", "Consultar ficha"}) {
            await(() -> visibleMemberRow(table, first.id()) != null);
            runOnFxThread(() -> {
                var row = visibleMemberRow(table, first.id());
                var button = row.lookupAll(".button").stream().map(Button.class::cast)
                        .filter(node -> label.equals(node.getAccessibleText())).findFirst().orElseThrow();
                button.fire();
                if ("Editar miembro".equals(label)) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertEquals(first.nombre(), ((javafx.scene.control.TextField) scene.lookup("#studentName")).getText());
                    ((Button) scene.lookup("#cancelStudent")).fire();
                } else if ("Eliminar miembro".equals(label)) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertTrue(scene.lookup("#confirmOperation").isVisible());
                    ((Button) scene.lookup("#cancelConfirmation")).fire();
                }
                return null;
            });
        }
        await(() -> detailShows(scene, first.nombre()));
        runOnFxThread(() -> {
            ((Button) scene.lookup("#back")).fire();
            return null;
        });
    }

    private void pointAtMember(Stage window, TableView<CharacterProfile> table, CharacterProfile member, Robot robot)
            throws Exception {
        runOnFxThread(() -> {
            window.toFront();
            window.requestFocus();
            if (visibleMemberRow(table, member.id()) == null) table.scrollTo(member);
            return null;
        });
        await(() -> window.isFocused() && visibleMemberRow(table, member.id()) != null);
        runOnFxThread(() -> {
            var row = visibleMemberRow(table, member.id());
            robot.mouseMove(row.localToScreen(50, row.getHeight() / 2));
            return null;
        });
        await(() -> {
            var row = visibleMemberRow(table, member.id());
            return row != null && row.isHover();
        });
    }

    private TableRow<?> visibleMemberRow(TableView<?> table, UUID memberId) {
        var viewport = table.lookup(".clipped-container");
        if (viewport == null) return null;
        var visible = viewport.localToScene(viewport.getLayoutBounds());
        return table.lookupAll(".table-row-cell").stream()
                .filter(TableRow.class::isInstance).map(TableRow.class::cast)
                .filter(row -> row.isVisible() && row.getItem() instanceof CharacterProfile member
                        && memberId.equals(member.id()) && visible.contains(row.localToScene(50, row.getHeight() / 2)))
                .findFirst().orElse(null);
    }

    private boolean detailShows(Scene scene, String name) {
        var heading = (Label) scene.lookup("#detailName");
        return scene.lookup("#detail").isVisible() && heading.isVisible()
                && scene.lookup("#detailTabs").isVisible() && name.equals(heading.getText());
    }

    private void assertFullStudentDetail(Stage window, TableView<CharacterProfile> table) throws Exception {
        Scene scene = window.getScene();
        int page = runOnFxThread(() -> (Integer) ((ComboBox<?>) scene.lookup("#page")).getValue());
        int size = runOnFxThread(() -> (Integer) ((ComboBox<?>) scene.lookup("#pageSize")).getValue());
        var robot = runOnFxThread(() -> {
            table.getSelectionModel().selectFirst();
            table.requestFocus();
            return new Robot();
        });
        await(() -> scene.getFocusOwner() == table);
        runOnFxThread(() -> {
            robot.keyType(KeyCode.ENTER);
            return null;
        });
        await(() -> detailShows(scene, "Harry Potter"));
        var tabs = runOnFxThread(() -> (TabPane) scene.lookup("#detailTabs"));
        runOnFxThread(() -> {
            assertEquals("Anuario Digital — Ficha — Harry Potter", window.getTitle());
            assertTrue(((ToggleButton) scene.lookup("#students-nav")).isSelected());
            assertEquals(java.util.List.of("Datos personales", "Magia (XML)", "Multimedia", "Ubicación"),
                    tabs.getTabs().stream().map(tab -> tab.getText()).toList());
            saveSnapshot(scene, "ficha-normal.png");
            tabs.getSelectionModel().select(1);
            return null;
        });
        await(() -> detailText(scene, "Ciervo"));
        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(detailText(scene, "Ciervo"));
            assertTrue(detailText(scene, "Varita de práctica"));
            saveSnapshot(scene, "ficha-magia.png");
            tabs.getSelectionModel().select(2);
            return null;
        });
        await(() -> detailText(scene, "No hay vídeos asociados"));
        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(detailText(scene, "Sin fotografía de perfil"));
            assertTrue(detailText(scene, "No hay vídeos asociados"));
            var thumbnail = scene.getRoot().lookupAll(".button").stream().filter(node ->
                    "Ampliar imagen 1".equals(node.getAccessibleText())).findFirst().orElseThrow();
            ((Button) thumbnail).fire();
            assertTrue(scene.lookup("#preview").isVisible());
            saveSnapshot(scene, "ficha-multimedia.png");
            tabs.getSelectionModel().select(3);
            return null;
        });
        await(() -> detailText(scene, "51.508120"));
        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(!detailText(scene, "Ubicación de demostración"));
            assertTrue(detailText(scene, "51.508120"));
            saveSnapshot(scene, "ficha-ubicacion.png");
            return null;
        });
        resizeContent(window, 640, 480);
        runOnFxThread(() -> {
            tabs.getSelectionModel().selectFirst();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertEquals(1, ((GridPane) scene.lookup("#personal")).getColumnCount());
            assertEquals(4, tabs.lookupAll(".tab").size());
            assertTrue(tabs.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance)
                    .map(ScrollBar.class::cast)
                    .noneMatch(bar -> bar.isVisible() && bar.getOrientation() == Orientation.HORIZONTAL));
            saveSnapshot(scene, "ficha-compacta.png");
            robot.keyType(KeyCode.F11);
            return null;
        });
        await(() -> window.isFullScreen() && !scene.lookup("#bar").isVisible());
        runOnFxThread(() -> {
            assertTrue(detailShows(scene, "Harry Potter"));
            saveSnapshot(scene, "ficha-pantalla-completa.png");
            robot.keyType(KeyCode.ESCAPE);
            return null;
        });
        await(() -> !window.isFullScreen() && scene.lookup("#bar").isVisible());
        runOnFxThread(() -> {
            ((Button) scene.lookup("#maximize")).fire();
            return null;
        });
        await(() -> "Restaurar".equals(scene.lookup("#maximize").getAccessibleText()));
        runOnFxThread(() -> {
            saveSnapshot(scene, "ficha-maximizada.png");
            ((Button) scene.lookup("#maximize")).fire();
            ((Button) scene.lookup("#back")).fire();
            assertEquals("Anuario Digital — Comunidad educativa", window.getTitle());
            assertEquals("POTTER", ((TextField) scene.lookup("#search")).getText());
            assertEquals(page, ((ComboBox<?>) scene.lookup("#page")).getValue());
            assertEquals(size, ((ComboBox<?>) scene.lookup("#pageSize")).getValue());
            assertEquals(TableColumn.SortType.DESCENDING, table.getSortOrder().getFirst().getSortType());
            assertEquals("Harry Potter", table.getSelectionModel().getSelectedItem().nombre());
            assertTrue(scene.getRoot().lookupAll(".house-filter").stream().map(ToggleButton.class::cast)
                    .anyMatch(filter -> filter.isSelected() && "Gryffindor".equals(filter.getText())));
            return null;
        });
        resizeContent(window, 1060, 740);
        runOnFxThread(() -> {
            ((TextField) scene.lookup("#search")).setText("Hermione");
            return null;
        });
        await(() -> table.getItems().size() == 1 && "Hermione Granger".equals(table.getItems().getFirst().nombre()));
        runOnFxThread(() -> {
            scene.getRoot().layout();
            studentRow(table, 0).lookupAll(".button").stream().map(Button.class::cast)
                    .filter(button -> "Consultar ficha".equals(button.getAccessibleText())).findFirst().orElseThrow().fire();
            return null;
        });
        await(() -> detailShows(scene, "Hermione Granger"));
        runOnFxThread(() -> {
            assertTrue(detailText(scene, "No registrado"));
            tabs.getSelectionModel().select(1);
            return null;
        });
        await(() -> detailText(scene, "Madera de vid"));
        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(detailText(scene, "Madera de vid"));
            assertTrue(!detailText(scene, "Varita de práctica"));
            tabs.getSelectionModel().select(3);
            return null;
        });
        await(() -> detailText(scene, "Ubicación no registrada"));
        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(detailText(scene, "Ubicación no registrada"));
            ((Button) scene.lookup("#back")).fire();
            return null;
        });
    }

    private boolean detailText(Scene scene, String text) {
        return scene.lookup("#detail").lookupAll(".label").stream().map(Label.class::cast)
                .anyMatch(label -> label.getText() != null && label.getText().contains(text));
    }

    private TableRow<?> studentRow(TableView<?> table, int index) {
        return table.lookupAll(".table-row-cell").stream()
                .filter(TableRow.class::isInstance).map(TableRow.class::cast)
                .filter(row -> row.getIndex() == index && !row.isEmpty()).findFirst().orElseThrow();
    }

    private void assertRealModeDoesNotUseDemo() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/personajes", exchange -> {
            try (exchange) {
                var response = "{\"items\":[],\"page\":1,\"size\":100,\"total\":0,\"total_pages\":0}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            assertApiListing(server);
        } finally {
            server.stop(0);
        }
    }

    private void assertApiListing(com.sun.net.httpserver.HttpServer server) throws Exception {
        var scene = runOnFxThread(() -> {
            var previous = System.clearProperty("anuario.students.demo");
            var oldBase = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
            try {
                Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                var alternate = new Scene(root, 1060, 740);
                ResponsiveLayout.configureScene(alternate);
                ((ToggleButton) alternate.lookup("#students-nav")).fire();
                root.applyCss();
                root.layout();
                return alternate;
            } finally {
                restoreProperty("anuario.students.demo", previous);
                restoreProperty("anuario.api.base-url", oldBase);
            }
        });
        await(() -> resultCount(scene).equals("0 resultados"));
        server.stop(0);
        runOnFxThread(() -> {
            ((TextField) scene.lookup("#search")).setText("sin conexión");
            return null;
        });
        await(() -> resultCount(scene).equals("Listado no disponible"));
        runOnFxThread(() -> {
            assertTrue(!scene.lookup("#demoNotice").isVisible());
            assertTrue(!scene.lookup("#create").isDisabled());
            assertEquals("Error de conexión con FastAPI.", textOf(scene, "#listing .content-status .content-status-secondary"));
            assertTrue(((TableView<?>) scene.lookup("#table")).getItems().isEmpty());
            return null;
        });
    }

    private String resultCount(Scene scene) {
        return ((Label) scene.lookup("#resultCount")).getText();
    }

    private void selectHouse(Scene scene, String text) throws Exception {
        runOnFxThread(() -> {
            var filter = scene.getRoot().lookupAll(".house-filter").stream().map(ToggleButton.class::cast)
                    .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
            filter.fire();
            assertTrue(filter.isSelected());
            return null;
        });
    }

    private void assertCaptionControls(Stage window) throws Exception {
        var clicks = new AtomicInteger();
        var robot = runOnFxThread(() -> {
            window.toFront();
            window.requestFocus();
            window.getScene().lookup("#shell").addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicks.incrementAndGet());
            var pointer = new Robot();
            pointer.mouseMove(window.getScene().getRoot().localToScreen(40, 100));
            return pointer;
        });
        await(window::isFocused);
        for (String id : new String[]{"minimize", "maximize", "close"}) {
            Button button = runOnFxThread(() -> (Button) window.getScene().lookup("#" + id));
            var originalBounds = runOnFxThread(() -> {
                var bar = (Region) window.getScene().lookup("#bar");
                assertEquals(bar.getHeight(), button.getHeight());
                assertEquals(44 * ResponsiveLayout.scale(button).get(), button.getWidth(), 1);
                var bounds = button.localToScene(button.getLayoutBounds());
                robot.mouseMove(button.localToScreen(button.getWidth() / 2, button.getHeight() / 2));
                return bounds;
            });
            Color hoverColor = Color.web(id.equals("close") ? "#A24F41" : "#70563A");
            await(() -> {
                window.getScene().getRoot().applyCss();
                return button.isHover() && hoverColor.equals(button.getBackground().getFills().getFirst().getFill());
            }, () -> id + ": ratón=" + robot.getMousePosition() + ", botón=" + button.localToScreen(button.getLayoutBounds())
                    + ", estados=" + button.getPseudoClassStates() + ", fondo=" + button.getBackground().getFills().getFirst().getFill());
            runOnFxThread(() -> {
                assertEquals(hoverColor, button.getBackground().getFills().getFirst().getFill());
                if (id.equals("close")) {
                    saveSnapshot(window.getScene(), "dashboard-caption-hover.png");
                }
                return null;
            });
            try {
                await(() -> window.isFocused() && button.isHover() && button.localToScreen(button.getLayoutBounds())
                        .contains(robot.getMousePosition()));
                runOnFxThread(() -> {
                    robot.mousePress(MouseButton.PRIMARY);
                    return null;
                });
                await(button::isPressed, () -> "Pulsación de " + id + ": foco=" + window.isFocused()
                        + ", puntero=" + robot.getMousePosition() + ", estados=" + button.getPseudoClassStates());
                runOnFxThread(() -> {
                    button.applyCss();
                    assertEquals(originalBounds, button.localToScene(button.getLayoutBounds()));
                    assertEquals(Color.TRANSPARENT, button.getBorder().getStrokes().getFirst().getTopStroke());
                    assertNotEquals(Color.web(id.equals("close") ? "#A24F41" : "#70563A"),
                            button.getBackground().getFills().getFirst().getFill());
                    robot.mouseMove(button.localToScreen(button.getWidth() / 2, button.getHeight() + 20));
                    return null;
                });
                await(() -> !button.isHover());
            } finally {
                runOnFxThread(() -> {
                    robot.mouseRelease(MouseButton.PRIMARY);
                    return null;
                });
            }
            await(() -> !button.isPressed());
        }
        assertEquals(0, clicks.get());
        runOnFxThread(() -> {
            assertTrue(window.isShowing() && !window.isIconified());
            assertEquals("Maximizar", window.getScene().lookup("#maximize").getAccessibleText());
            window.getScene().lookup("#minimize").requestFocus();
            robot.keyType(KeyCode.TAB);
            return null;
        });
        await(() -> ((Button) window.getScene().lookup("#maximize")).isFocusVisible());
        runOnFxThread(() -> {
            var maximize = (Button) window.getScene().lookup("#maximize");
            maximize.applyCss();
            assertEquals(Color.web("#F7EFE4"), maximize.getBorder().getStrokes().getFirst().getTopStroke());
            saveSnapshot(window.getScene(), "dashboard-caption-keyboard.png");
            return null;
        });
    }

    private void assertFullScreenRoundTrip(Stage window, KeyCode exitKey) throws Exception {
        runOnFxThread(() -> {
            window.toFront();
            window.requestFocus();
            return null;
        });
        await(window::isFocused);
        var prior = runOnFxThread(() -> new Rectangle2D(window.getX(), window.getY(), window.getWidth(), window.getHeight()));
        var screen = runOnFxThread(() -> Screen.getScreensForRectangle(
                prior.getMinX() + prior.getWidth() / 2, prior.getMinY() + prior.getHeight() / 2, 1, 1)
                .stream().findFirst().orElse(Screen.getPrimary()).getBounds());
        var priorSceneHeight = runOnFxThread(() -> window.getScene().getHeight());
        runOnFxThread(() -> {
            new Robot().keyType(KeyCode.F11);
            return null;
        });
        await(() -> window.isFullScreen() && Math.abs(window.getScene().getHeight() - screen.getHeight()) < 2,
                () -> "F11: pantalla completa=" + window.isFullScreen() + ", foco=" + window.isFocused()
                        + ", altura de escena=" + window.getScene().getHeight() + ", monitor=" + screen);
        runOnFxThread(() -> {
            Scene scene = window.getScene();
            scene.getRoot().layout();
            var bar = scene.lookup("#bar");
            assertTrue(!bar.isVisible() && !bar.isManaged());
            assertEquals(0, scene.lookup("#sidebar").localToScene(0, 0).getY(), 0.01);
            assertSidebarFits(scene);
            saveSnapshot(scene, "dashboard-fullscreen-" + exitKey + ".png");
            new Robot().keyType(exitKey);
            return null;
        });
        await(() -> !window.isFullScreen() && Math.abs(window.getScene().getHeight() - priorSceneHeight) < 2);
        runOnFxThread(() -> {
            assertEquals(prior.getMinX(), window.getX(), 1);
            assertEquals(prior.getMinY(), window.getY(), 1);
            assertEquals(prior.getWidth(), window.getWidth(), 1);
            assertEquals(prior.getHeight(), window.getHeight(), 1);
            assertTrue(window.getScene().lookup("#bar").isVisible() && window.getScene().lookup("#bar").isManaged());
            return null;
        });
    }

    private void assertWindowGestures(Stage window) throws Exception {
        runOnFxThread(() -> {
            window.toFront();
            window.requestFocus();
            return null;
        });
        await(window::isFocused);
        var captionNode = runOnFxThread(() -> window.getScene().lookup(".window-caption"));
        var caption = new javafx.geometry.Point2D(300, 20);
        var startX = runOnFxThread(window::getX);
        runOnFxThread(() -> {
            drag(captionNode, caption, 30, 20);
            return null;
        });
        await(() -> Math.abs(window.getX() - startX - 30) < 2);

        var startWidth = runOnFxThread(window::getWidth);
        var startHeight = runOnFxThread(window::getHeight);
        var corner = runOnFxThread(() -> window.getScene().getRoot().localToScreen(startWidth - 2, startHeight - 2));
        runOnFxThread(() -> {
            var root = window.getScene().getRoot();
            drag(root, root.screenToLocal(corner), -40, -30);
            return null;
        });
        await(() -> Math.abs(window.getWidth() - startWidth + 40) < 2
                && Math.abs(window.getHeight() - startHeight + 30) < 2);

        runOnFxThread(() -> {
            var scene = captionNode.localToScene(caption);
            var screen = captionNode.localToScreen(caption);
            javafx.event.Event.fireEvent(captionNode, new MouseEvent(MouseEvent.MOUSE_CLICKED,
                    scene.getX(), scene.getY(), screen.getX(), screen.getY(), MouseButton.PRIMARY, 2,
                    false, false, false, false, false, false, false, false, false, true,
                    new javafx.scene.input.PickResult(captionNode, scene.getX(), scene.getY())));
            return null;
        });
        await(() -> "Restaurar".equals(window.getScene().lookup("#maximize").getAccessibleText()));
        runOnFxThread(() -> {
            var maximize = window.getScene().lookup("#maximize");
            maximize.requestFocus();
            sendKey(maximize, KeyCode.SPACE);
            javafx.event.Event.fireEvent(maximize, new javafx.scene.input.KeyEvent(
                    javafx.scene.input.KeyEvent.KEY_RELEASED, "", "", KeyCode.SPACE, false, false, false, false));
            return null;
        });
        await(() -> "Maximizar".equals(window.getScene().lookup("#maximize").getAccessibleText())
                && Math.abs(window.getWidth() - startWidth + 40) < 2);
    }

    private void assertSidebarNavigation(Stage window) throws Exception {
        var scene = window.getScene();
        var home = runOnFxThread(() -> (ToggleButton) scene.lookup("#home-nav"));
        var students = runOnFxThread(() -> (ToggleButton) scene.lookup("#students-nav"));
        runOnFxThread(() -> {
            window.toFront();
            home.requestFocus();
            return null;
        });
        await(() -> scene.getFocusOwner() == home);
        runOnFxThread(() -> {
            sendKey(home, KeyCode.TAB);
            assertSame(students, scene.getFocusOwner());
            students.applyCss();
            assertEquals(Color.web("#D4B58E"), students.getBorder().getStrokes().getFirst().getTopStroke());
            sendKey(students, KeyCode.SPACE);
            javafx.event.Event.fireEvent(students, new javafx.scene.input.KeyEvent(
                    javafx.scene.input.KeyEvent.KEY_RELEASED, "", "", KeyCode.SPACE, false, false, false, false));
            assertTrue(students.isSelected());
            javafx.event.Event.fireEvent(students, new javafx.scene.input.KeyEvent(
                    javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, true, false, false, false));
            assertSame(home, scene.getFocusOwner());
            sendKey(home, KeyCode.ENTER);
            assertTrue(home.isSelected());
            return null;
        });
        for (String section : new String[]{"students", "media", "reports", "sync", "settings", "about", "home"}) {
            var link = runOnFxThread(() -> (ToggleButton) scene.lookup("#" + section + "-nav"));
            runOnFxThread(() -> {
                var sceneCenter = link.localToScene(link.getWidth() / 2, link.getHeight() / 2);
                var screenCenter = link.localToScreen(link.getWidth() / 2, link.getHeight() / 2);
                sendMouse(link, MouseEvent.MOUSE_PRESSED, sceneCenter, screenCenter, true, true);
                sendMouse(link, MouseEvent.MOUSE_RELEASED, sceneCenter, screenCenter, false, true);
                assertTrue(link.isSelected());
                if (List.of("sync", "settings", "about").contains(section)) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertTrue(scene.lookup(".info-panel") != null);
                    saveSnapshot(scene, "auditoria-" + section + ".png");
                }
                return null;
            });
        }
    }

    private static void drag(javafx.scene.Node target, javafx.geometry.Point2D local, double dx, double dy) {
        var scene = target.localToScene(local);
        var screen = target.localToScreen(local);
        sendMouse(target, MouseEvent.MOUSE_PRESSED, scene, screen, true, true);
        sendMouse(target, MouseEvent.MOUSE_DRAGGED, scene.add(dx, dy), screen.add(dx, dy), true, false);
        sendMouse(target, MouseEvent.MOUSE_RELEASED, scene.add(dx, dy), screen.add(dx, dy), false, false);
    }

    private static void sendMouse(javafx.scene.Node target, javafx.event.EventType<MouseEvent> type,
                                  javafx.geometry.Point2D scene, javafx.geometry.Point2D screen,
                                  boolean primaryDown, boolean still) {
        javafx.event.Event.fireEvent(target, new MouseEvent(type, scene.getX(), scene.getY(), screen.getX(),
                screen.getY(), MouseButton.PRIMARY, 1, false, false, false, false, primaryDown,
                false, false, false, false, still, new javafx.scene.input.PickResult(target, scene.getX(), scene.getY())));
    }

    private void assertDashboardAt(Scene scene, int columns) {
        assertGrid(scene, columns);
        assertSidebarFits(scene);
        if (columns == 2 && scene.getHeight() >= 600) {
            assertDashboardFillsWindow(scene);
        }
    }

    private void assertBackground(Scene scene) {
        Region main = (Region) scene.lookup("#mainArea");
        var artwork = (ImageView) scene.lookup("#mainBackground");
        var image = artwork.getImage();
        var box = artwork.getBoundsInParent();
        assertEquals(Color.web("#F7EFE4"), main.getBackground().getFills().getFirst().getFill());
        assertTrue(image.getUrl().endsWith("/images/backgrounds/castillo-pergamino.png"));
        assertTrue(!image.isError() && artwork.isVisible() && artwork.isMouseTransparent());
        assertEquals(image.getWidth() / image.getHeight(), box.getWidth() / box.getHeight(), 0.001);
        assertEquals(main.getWidth(), box.getMaxX(), 0.01);
        assertEquals(0, box.getMinY(), 0.01);
        assertTrue(box.getWidth() >= main.getWidth() - 0.01 && box.getHeight() >= main.getHeight() - 0.01);
        assertTrue(((Region) scene.lookup("#sidebar")).getBackground().getImages().isEmpty());
    }

    private void assertStableSidebar(Scene scene) {
        ScrollPane center = (ScrollPane) scene.lookup("#viewport");
        var sidebar = scene.lookup("#sidebar");
        var menu = (VBox) scene.lookup("#menu");
        var sidebarBounds = sidebar.getBoundsInParent();
        var menuBounds = menu.getChildren().stream()
                .map(item -> item.localToScene(item.getLayoutBounds())).toList();
        assertTrue(hasVerticalScrollbar(center));

        ((ToggleButton) scene.lookup("#settings-nav")).fire();
        scene.lookup(".text-field").requestFocus();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertTrue(scene.getFocusOwner() instanceof javafx.scene.control.TextField);
        assertTrue(!hasVerticalScrollbar(center));
        assertTrue(!scene.lookup("#mainBackground").isVisible());
        assertEquals(sidebarBounds, sidebar.getBoundsInParent());
        assertEquals(menuBounds, menu.getChildren().stream()
                .map(item -> item.localToScene(item.getLayoutBounds())).toList());

        ((ToggleButton) scene.lookup("#home-nav")).fire();
        center.requestFocus();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        assertSame(center, scene.getFocusOwner());
        assertEquals(Insets.EMPTY, center.getBackground().getOutsets());
        assertEquals(sidebarBounds, sidebar.getBoundsInParent());
        assertEquals(menuBounds, menu.getChildren().stream()
                .map(item -> item.localToScene(item.getLayoutBounds())).toList());
        assertTrue(hasVerticalScrollbar(center));
        assertSidebarFits(scene);
    }

    private boolean hasVerticalScrollbar(ScrollPane pane) {
        return pane.lookupAll(".scroll-bar").stream().anyMatch(node ->
                node instanceof ScrollBar bar && bar.getOrientation() == Orientation.VERTICAL && bar.isVisible());
    }

    private void assertSidebarFits(Scene scene) {
        var brand = (Region) scene.lookup("#brand");
        var logo = (ImageView) scene.lookup("#brandLogo");
        var logoBounds = logo.getBoundsInParent();
        assertEquals(brand.getWidth() / 2, (logoBounds.getMinX() + logoBounds.getMaxX()) / 2, 1);
        assertEquals(logo.getViewport().getWidth() / logo.getViewport().getHeight(),
                logoBounds.getWidth() / logoBounds.getHeight(), 0.01);
        assertTrue(logoBounds.getWidth() <= brand.getWidth() * 0.75);
        assertTrue(logoBounds.getWidth() >= 50, () -> "Logo: " + logoBounds.getWidth());
        if (scene.getHeight() >= 950) {
            assertTrue(logoBounds.getWidth() >= brand.getWidth() * 0.65,
                    () -> "Logo: " + logoBounds.getWidth() + " de " + brand.getWidth());
        }
        assertFullText((Label) scene.lookup("#brandTitle"));
        assertFullText((Label) scene.lookup("#brandSubtitle"));
        var menu = (VBox) scene.lookup("#menu");
        for (var choice : menu.getChildren()) {
            assertFullText((Labeled) choice);
        }
        var lastItem = menu.getChildren().getLast();
        var refresh = scene.lookup("#refreshConnection");
        var footer = scene.lookup(".connection-panel");
        assertTrue(lastItem.localToScene(lastItem.getLayoutBounds()).getMaxY()
                <= footer.localToScene(footer.getLayoutBounds()).getMinY());
        assertTrue(refresh.localToScene(refresh.getLayoutBounds()).getMaxY() <= scene.getHeight());
    }

    private void resizeContent(Stage window, int width, int height) throws Exception {
        double captionHeight = ResponsiveLayout.CAPTION_HEIGHT;
        runOnFxThread(() -> {
            // During asynchronous restore the stage can report its new size before the scene.
            double frameWidth = width + Math.max(0, window.getWidth() - window.getScene().getWidth());
            double frameHeight = height + captionHeight + Math.max(0, window.getHeight() - window.getScene().getHeight());
            // Sizes below the normal minimum exercise the fallback for a smaller work area.
            if (frameWidth < window.getMinWidth()) window.setMinWidth(frameWidth);
            if (frameHeight < window.getMinHeight()) window.setMinHeight(frameHeight);
            window.setWidth(frameWidth);
            window.setHeight(frameHeight);
            return null;
        });
        await(() -> Math.abs(window.getScene().getWidth() - width) < 1
                && Math.abs(window.getScene().getHeight() - height - captionHeight) < 1);
    }

    private void assertStableSelection(Scene scene, ToggleButton selected) {
        scene.lookup("#home-nav").requestFocus();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        var bounds = selected.getBoundsInParent();
        var padding = selected.getInsets();
        var border = selected.getBorder().getStrokes().getFirst();
        for (String state : new String[]{"hover", "pressed", "focused", "keyboard-focus"}) {
            var pseudoClass = PseudoClass.getPseudoClass(state);
            selected.pseudoClassStateChanged(pseudoClass, true);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var current = selected.getBorder().getStrokes().getFirst();
            assertEquals(bounds, selected.getBoundsInParent(), state);
            assertEquals(padding, selected.getInsets(), state);
            assertEquals(border.getWidths(), current.getWidths(), state);
            assertEquals(border.getInsets(), current.getInsets(), state);
            if (state.equals("keyboard-focus")) {
                assertNotEquals(border.getTopStroke(), current.getTopStroke());
            }
            selected.pseudoClassStateChanged(pseudoClass, false);
        }
    }

    private void assertGrid(Scene scene, int expectedColumns) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        GridPane grid = (GridPane) scene.lookup("#shortcuts");
        assertBackground(scene);
        assertEquals(expectedColumns, grid.getColumnCount());
        for (var card : grid.getChildren()) {
            assertTrue(card.getLayoutX() + card.getLayoutBounds().getWidth() <= grid.getWidth() + 1);
            for (String style : new String[]{".card-title", ".card-description"}) {
                assertFullText((Label) card.lookup(style));
            }
            var icon = card.lookup(".card-icon");
            var title = card.lookup(".card-title");
            var description = card.lookup(".card-description");
            assertTrue(icon.getBoundsInParent().getMaxY() <= title.getBoundsInParent().getMinY());
            assertTrue(title.getBoundsInParent().getMaxY() <= description.getBoundsInParent().getMinY());
            assertEquals(icon.getLayoutBounds().getWidth(), icon.getLayoutBounds().getHeight(), 0.01);
        }
    }

    private void assertFullText(Labeled label) {
        Text text = (Text) label.lookup(".text");
        assertEquals(label.getText(), text.getText(), () -> label.getScene().getWidth() + "x"
                + label.getScene().getHeight() + ": " + label.getLayoutBounds()
                + ", parent " + label.getParent().getLayoutBounds());
        var textBounds = text.localToScene(text.getLayoutBounds());
        var labelBounds = label.localToScene(label.getLayoutBounds());
        assertTrue(textBounds.getMinY() >= labelBounds.getMinY() - 1
                && textBounds.getMaxY() <= labelBounds.getMaxY() + 1, label.getText());
    }

    private void assertDashboardFillsWindow(Scene scene) {
        assertGrid(scene, 2);
        var lastCard = scene.lookup("#sync-shortcut");
        double bottomMargin = scene.getHeight() - lastCard.localToScene(lastCard.getBoundsInLocal()).getMaxY();
        assertTrue(bottomMargin >= 0 && bottomMargin <= scene.getHeight() * 0.13, "Margen inferior: " + bottomMargin);
    }

    private void await(Callable<Boolean> condition) throws Exception {
        await(condition, () -> "La ventana no alcanzó el estado esperado");
    }

    private void await(Callable<Boolean> condition, Callable<String> diagnostic) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (runOnFxThread(condition)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(runOnFxThread(diagnostic));
    }

    @Test
    void transferScreens(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        var source = new es.legadoescamado.anuario.characters.MockCharacterRepository(temporary.resolve("demo.json"));
        runOnFxThread(() -> {
            var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/students.fxml"), Texts.bundle());
            var scene = new Scene(new ConfirmationDialog(loader.load()), 1060, 740);
            ResponsiveLayout.configureScene(scene);
            StudentsController students = loader.getController();
            students.open(source, false);
            ((Button) scene.lookup("#create")).fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            ((TextField) scene.lookup("#studentName")).setText("Borrador pendiente");
            students.updateYearbook();
            assertTrue(students.hasForm());
            assertEquals("Borrador pendiente", ((TextField) scene.lookup("#studentName")).getText());
            return null;
        });
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var posts = new java.util.concurrent.atomic.AtomicInteger();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var release = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/", x -> {
            try (x) {
                String path = x.getRequestURI().getPath();
                boolean post = x.getRequestMethod().equals("POST");
                if (post) {
                    posts.incrementAndGet();
                    try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                }
                if (path.contains("personajes")) reads.incrementAndGet();
                var bytes = (post ? """
                        {"id":"00000000-0000-0000-0000-000000000001","origen":"potterdb","estado":"completado",
                         "secuencia":4,"paginas":1,"registros":3,"aceptados":2,"rechazados":1}
                        """ : """
                        {"paths":{"/api/v1/importaciones":{"post":{}}}}
                        """).getBytes();
                x.sendResponseHeaders(post ? 201 : path.equals("/openapi.json") ? 200 : 503,bytes.length);
                x.getResponseBody().write(bytes);
            }
        });
        server.start();
        String old = System.setProperty("anuario.api.base-url","http://127.0.0.1:" + server.getAddress().getPort());
        String demo = System.setProperty("anuario.students.demo","false");
        Stage stage = null;
        try {
            stage = runOnFxThread(() -> {
                var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                var window = new Stage();
                var view = new Scene(new ConfirmationDialog(loader.load()),1280,850);
                window.setScene(view);
                ResponsiveLayout.configureScene(view);
                ((ShellController) loader.getController()).installKeyboardNavigation(window);
                window.show();
                ((ToggleButton)view.lookup("#sync-nav")).fire();
                return window;
            });
            var view = stage.getScene();
            await(() -> !view.lookup("#importPotter").isDisabled());
            runOnFxThread(() -> {
                key(view,KeyCode.ALT,false,false);
                assertTrue(keyTipCodes(view).containsAll(List.of("HU","HB")), keyTipCodes(view).toString());
                key(view,KeyCode.H,false,false);
                key(view,KeyCode.B,false,false);
                ((Button)view.lookup("#confirmOperation")).fire();
                return null;
            });
            await(() -> posts.get() == 1);
            runOnFxThread(() -> {
                var action = (Button)view.lookup("#importPotter");
                assertTrue(action.isDisabled());
                action.fire();
                return null;
            });
            release.countDown();
            await(() -> reads.get() > 0 && !view.lookup("#importPotter").isDisabled());
            assertEquals(1,posts.get());
            var windowForScreens = stage;
            runOnFxThread(() -> {
                windowForScreens.setMaximized(true);
                return null;
            });
            await(() -> windowForScreens.isMaximized() && Math.abs(view.getWidth() - windowForScreens.getWidth()) < 50
                    && Math.abs(view.getHeight() - windowForScreens.getHeight()) < 90);
            runOnFxThread(() -> {
                saveSnapshot(view,"lote-simulado.png");
                captureServicePanels(view, "max");
                windowForScreens.setMaximized(false);
                return null;
            });
            await(() -> !windowForScreens.isMaximized());
            runOnFxThread(() -> {
                windowForScreens.setWidth(1000);
                windowForScreens.setHeight(720);
                return null;
            });
            await(() -> Math.abs(windowForScreens.getWidth() - 1000) < 2 && Math.abs(windowForScreens.getHeight() - 720) < 2
                    && view.getWidth() <= 1000 && view.getHeight() <= 720);
            runOnFxThread(() -> {
                captureServicePanels(view, "min");
                ((ToggleButton)view.lookup("#reports-nav")).fire();
                view.getRoot().applyCss();
                view.getRoot().layout();
                key(view,KeyCode.ALT,false,false);
                assertTrue(keyTipCodes(view).contains("HV"), keyTipCodes(view).toString());
                return null;
            });
        } finally {
            release.countDown();
            var window = stage;
            if (window != null) runOnFxThread(() -> { window.hide(); return null; });
            server.stop(0);
            restoreProperty("anuario.api.base-url",old);
            restoreProperty("anuario.students.demo",demo);
        }
        runOnFxThread(() -> {
            for (int width : new int[]{1280, 960}) {
                Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                var scene = new Scene(new ConfirmationDialog(root), width, width == 960 ? 680 : 850);
                ResponsiveLayout.configureScene(scene);
                for (String section : new String[]{"reports", "sync"}) {
                    ((ToggleButton) scene.lookup("#" + section + "-nav")).fire();
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    org.junit.jupiter.api.Assertions.assertNotNull(scene.lookup(section.equals("reports") ? "#exportCsv" : "#importPotter"));
                    saveSnapshot(scene, section + "-" + width + ".png");
                }
            }
            var loader = new FXMLLoader(ReportsController.class.getResource("fxml/reports.fxml"), Texts.bundle());
            Parent reports = loader.load();
            ((ReportsController) loader.getController()).saveCsv(null);
            assertTrue(((javafx.scene.control.Label) loader.getNamespace().get("csvStatus")).getText().contains("cancelada"));
            return null;
        });
    }

    @Test
    void failedImportCannotDisplayPreviousBatchMetrics() throws Exception {
        runOnFxThread(() -> {
            var loader = new FXMLLoader(getClass().getResource("fxml/sync.fxml"), Texts.bundle());
            var sync = new SyncView();
            loader.setController(sync);
            loader.load();
            sync.configure(new Label(), new Label(), false);
            var metrics = (Node) loader.getNamespace().get("metrics");
            var times = (Label) loader.getNamespace().get("times");
            sync.showBatch(new es.legadoescamado.anuario.api.Transfers.Batch(java.util.UUID.randomUUID(),
                    "potterdb", "completado", 7L, 1, 3, 2, 1, null, null, null, null, null, null, null, null));
            assertTrue(metrics.isVisible());
            assertFalse(times.getText().isEmpty());
            sync.clearBatch();
            sync.outcome.setText("HTTP 503");
            assertFalse(metrics.isVisible());
            assertFalse(metrics.isManaged());
            assertFalse(times.isVisible());
            assertFalse(((Node)loader.getNamespace().get("result")).isVisible());
            return null;
        });
    }

    @Test
    void languageSelectionIsIndependentOfApi(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
        var originalLanguage = Texts.activeLanguage();
        var path = temporary.resolve("api.txt");
        String old = System.setProperty("anuario.api.settings",path.toString());
        try {
            var view = runOnFxThread(() -> {
                var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/fxml/shell.fxml"), Texts.bundle());
                var window = new Stage();
                var scene = new Scene(new ConfirmationDialog(loader.load()),1000,720);
                window.setScene(scene);
                ResponsiveLayout.configureScene(scene);
                ((ShellController) loader.getController()).installKeyboardNavigation(window);
                window.show();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var home = (javafx.scene.control.ComboBox<?>) scene.lookup("#language");
                assertEquals(List.of("Castellano", "Euskera", "Inglés"),
                        home.getItems().stream().map(Object::toString).toList());
                assertEquals(Texts.Language.ES, home.getValue());
                assertTrue(home.isFocusTraversable());
                assertEquals(Texts.tr("language"), home.getAccessibleText());
                var row = home.getParent();
                assertTrue(row.localToScene(row.getBoundsInLocal()).getMaxY()
                        <= scene.lookup("#hero").localToScene(scene.lookup("#hero").getBoundsInLocal()).getMinY());
                home.getSelectionModel().select(2);
                assertNull(scene.lookup("#saveLanguage"));
                assertEquals(Texts.Language.EN, Texts.activeLanguage());
                assertEquals("Settings", ((ToggleButton) scene.lookup("#settings-nav")).getText());
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertEquals(List.of("Spanish", "Basque", "English"),
                        ((javafx.scene.control.ComboBox<?>) scene.lookup("#language")).getItems()
                                .stream().map(Object::toString).toList());
                ((ToggleButton) scene.lookup("#settings-nav")).fire();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertEquals(Texts.Language.EN, ((javafx.scene.control.ComboBox<?>) scene.lookup("#language")).getValue());
                ((javafx.scene.control.TextField) scene.lookup("#apiUrl")).setText("http://localhost:8123");
                return scene;
            });
            try {
                runOnFxThread(() -> {
                    var language = (javafx.scene.control.ComboBox<?>) view.lookup("#language");
                    assertEquals(3, language.getItems().size());
                    language.getSelectionModel().select(1);
                    assertNull(view.lookup("#saveLanguage"));
                    assertEquals(Texts.tr("configuracion"), ((ToggleButton) view.lookup("#settings-nav")).getText());
                    return null;
                });
                await(() -> !view.lookup("#language").isDisabled());
                assertEquals(Texts.Language.EU, Texts.activeLanguage());
                assertFalse(java.nio.file.Files.exists(temporary.resolve("idioma.txt")));
                runOnFxThread(() -> {
                    assertEquals("http://localhost:8123", ((javafx.scene.control.TextField) view.lookup("#apiUrl")).getText());
                    ((ToggleButton) view.lookup("#home-nav")).fire();
                    assertEquals(Texts.Language.EU, ((javafx.scene.control.ComboBox<?>) view.lookup("#language")).getValue());
                    assertNull(view.lookup("#saveLanguage"));
                    return null;
                });
                assertFalse(java.nio.file.Files.exists(path));
            } finally { runOnFxThread(() -> {view.getWindow().hide(); return null;}); }
        } finally { restoreProperty("anuario.api.settings",old); Texts.activate(originalLanguage); }
    }

    private void captureServicePanels(Scene scene, String size) throws Exception {
        double height = 0;
        for (String section : List.of("sync", "settings")) {
            ((ToggleButton) scene.lookup("#" + section + "-nav")).fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertTrue(scene.lookup("#refreshConnection").isVisible());
            assertNull(scene.lookup("#checkSyncHealth"));
            var actions = scene.getRoot().lookupAll(".service-button");
            assertEquals(section.equals("sync") ? 2 : 4, actions.size());
            for (Node node : actions) {
                var button = (Button) node;
                if (height == 0) height = button.getHeight();
                assertEquals(height, button.getHeight(), 0.1);
                assertFullText(button);
            }
            saveSnapshot(scene, section + "-" + size + ".png");
        }
    }

    private void saveSnapshot(Scene scene, String filename) throws Exception {
        saveImage(scene.snapshot(null), filename);
    }

    private void saveImage(WritableImage snapshot, String filename) throws Exception {
        saveImage(snapshot, Path.of(System.getProperty("anuario.ui.evidence", "target"), filename));
    }

    private void saveImage(WritableImage snapshot, Path file) throws Exception {
        java.nio.file.Files.createDirectories(file.toAbsolutePath().getParent());
        int width = (int) snapshot.getWidth();
        int height = (int) snapshot.getHeight();
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var pixels = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
        snapshot.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        ImageIO.write(image, "png", file.toFile());
    }

    private <T> T runOnFxThread(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
