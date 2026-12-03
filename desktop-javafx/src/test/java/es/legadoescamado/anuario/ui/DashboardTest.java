package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.AnuarioApp;
import es.legadoescamado.anuario.characters.CharacterProfile;
import es.legadoescamado.anuario.characters.CharacterRepository;
import es.legadoescamado.anuario.characters.MemberEligibility;
import es.legadoescamado.anuario.characters.SpeciesCatalog;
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
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TableRow;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.stage.Screen;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
                assertEquals(List.of("size=10&page=1"), requests);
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
                String combined = "size=5&q=%C3%81lias&casa=Gryffindor&rol=Estudiante";
                await(() -> requests.getLast().equals(combined + "&page=1") && resultCount(scene).equals("1–5 de 21 resultados"));
                int beforeSpecies = requests.size();
                runOnFxThread(() -> {
                    var combo = (ComboBox<?>) scene.lookup("#speciesFilter");
                    combo.requestFocus();
                    combo.show();
                    combo.getEditor().setText("hÓmbre");
                    assertTrue(combo.getItems().stream().anyMatch(value -> "Hombre lobo".equals(value.toString())));
                    combo.getEditor().setText("WEREWOLF");
                    assertTrue(combo.getItems().stream().anyMatch(value -> "Hombre lobo".equals(value.toString())));
                    assertEquals("Todas las especies", combo.getValue().toString());
                    return null;
                });
                await(() -> ((ComboBox<?>) scene.lookup("#speciesFilter")).isShowing());
                runOnFxThread(() -> { new Robot().keyType(KeyCode.ENTER); return null; });
                String werewolf = combined + "&especie=Human+%28werewolf%29";
                await(() -> requests.getLast().equals(werewolf + "&page=1") && resultCount(scene).equals("1–5 de 21 resultados"));
                assertEquals(beforeSpecies + 1, requests.size());
                runOnFxThread(() -> { fire(scene, "#next"); return null; });
                await(() -> resultCount(scene).equals("6–10 de 21 resultados"));
                assertEquals(werewolf + "&page=2", requests.getLast());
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
                assertEquals("size=5&page=1", requests.getLast());
                runOnFxThread(() -> {
                    assertEquals("", ((TextField) scene.lookup("#search")).getText());
                    assertEquals("Todos los roles", ((ComboBox<?>) scene.lookup("#roleFilter")).getValue());
                    assertEquals("Todas las especies", ((ComboBox<?>) scene.lookup("#speciesFilter")).getValue().toString());
                    assertEquals("", ((TextField) scene.lookup("#customSpeciesFilter")).getText());
                    assertTrue(!scene.lookup("#speciesCustomControls").isManaged());
                    select(scene, "#speciesFilter", SpeciesCatalog.forValue("Ghost"));
                    return null;
                });
                await(() -> scene.lookup("#listing .content-status").isVisible());
                runOnFxThread(() -> {
                    assertEquals("Tiempo de espera agotado.", textOf(scene, "#listing .content-status-secondary"));
                    assertTrue(!scene.lookup("#home-nav").isDisabled());
                    releaseTimeout.countDown();
                    fire(scene, "#listing #retryContentStatus");
                    return null;
                });
                await(() -> resultCount(scene).equals("1–5 de 21 resultados"));
                assertEquals("size=5&especie=Human+%28formerly%29%2C+Ghost&page=1", requests.getLast());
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
            runOnFxThread(() -> {
                var point = otherCell.localToScreen(otherCell.getWidth() / 2, otherCell.getHeight() / 2);
                var robot = new Robot();
                robot.mouseMove(point);
                robot.mouseClick(MouseButton.PRIMARY);
                return null;
            });
            await(() -> SpeciesCatalog.OTHER.equals(combo.getValue()) && !combo.isShowing());
            runOnFxThread(() -> { combo.requestFocus(); return null; });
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
                                {"items":[%s],"page":1,"size":10,"total":1,"total_pages":1}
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
                        Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
                                {"items":[%s],"page":1,"size":10,"total":1,"total_pages":1}
                                """.formatted(row), "");
                        return;
                    }
                    requests.add(exchange.getRequestURI().getPath());
                    try {
                        switch (requests.size()) {
                            case 1 -> firstResponse.await(12, TimeUnit.SECONDS);
                            case 2 -> {
                                secondResponse.await(8, TimeUnit.SECONDS);
                                respond(exchange, 503, "{}", "service-reference");
                            }
                            case 3 -> respond(exchange, 404, "{}", "missing-reference");
                            case 4 -> respond(exchange, 200, "{}", "protocol-reference");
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
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                assertDetailError(scene, "El miembro solicitado ya no está disponible.", "missing-reference");
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                assertDetailError(scene, "No se ha podido cargar la información del miembro.", "protocol-reference");
                runOnFxThread(() -> { fire(scene, "#detail #retryContentStatus"); return null; });
                await(() -> detailShows(scene, "Miembro de prueba") && !scene.lookup("#detail .content-status").isVisible());
                assertEquals(java.util.Collections.nCopies(5, "/api/v1/personajes/" + id), requests);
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
            var loader = new FXMLLoader(AnuarioApp.class.getResource("ui/students.fxml"));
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
    void editsMembersThroughExistingScreensAgainstIsolatedHttp() throws Exception {
        var fixture = new CrudFixture();
        fixture.server.start();
        Stage stage = null;
        try {
            stage = runOnFxThread(() -> {
                var previous = System.clearProperty("anuario.students.demo");
                var base = System.setProperty("anuario.api.base-url", "http://127.0.0.1:" + fixture.server.getAddress().getPort());
                try {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
                var table = (TableView<?>) scene.lookup("#table");
                var listed = (CharacterProfile) table.getItems().getFirst();
                assertEquals("Miembro aislado", listed.nombre());
                assertEquals("Hombre lobo", table.getColumns().get(2).getCellData(0));
                assertTrue(detailText(scene, "Hombre lobo"));
                var tabs = (TabPane) scene.lookup("#detailTabs");
                for (int i = 0; i < tabs.getTabs().size(); i++) {
                    tabs.getSelectionModel().select(i);
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertEquals(i == 0, scene.lookup("#edit").isVisible());
                    assertEquals(i == 0, scene.lookup("#edit").isManaged());
                    assertEquals(i == 0, scene.lookup("#deleteMember").isVisible());
                    assertEquals(i == 0, scene.lookup("#deleteMember").isManaged());
                    assertTrue(scene.lookup("#back").isVisible());
                    if (i == 1) {
                        assertTrue(detailText(scene, "Ciervo de prueba"));
                        assertEquals(null, scene.lookup("#documentAction"));
                    }
                }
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
                ((TabPane) scene.lookup("#detailTabs")).getSelectionModel().selectFirst();
                fire(scene, "#deleteMember");
                fire(scene, "#cancelConfirmation");
                assertEquals(3, fixture.writes.size());
                fire(scene, "#deleteMember");
                fire(scene, "#confirmOperation");
                fire(scene, "#deleteMember");
                return null;
            });
            await(() -> scene.lookup("#table").isVisible() && resultCount(scene).equals("0 resultados"));
            assertEquals(4, fixture.writes.size());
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
                        output.put("page", 1).put("size", 10).put("total", count).put("total_pages", count);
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
                        case "DELETE" -> { member = null; status = 204; }
                        default -> throw new IllegalStateException(method);
                    }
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
            runOnFxThread(() -> {
                sendKey(scene.lookup("#settings-nav"), KeyCode.ENTER);
                ((TextField) scene.lookup("#apiUrl")).setText("https://example.invalid/another-server");
                return null;
            });
            long remaining = TimeUnit.SECONDS.toNanos(2) - (System.nanoTime() - requestStarted);
            if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            assertEquals(1L, replied.getCount());
            release.countDown();
            assertTrue(replied.await(2, TimeUnit.SECONDS));
            Thread.sleep(350);
            runOnFxThread(() -> {
                assertTrue(!((Label) scene.lookup("#apiSettingsResult")).getText().contains("HTTP 502"));
                assertTrue(!scene.lookup("#testApiConnection").isDisabled());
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
                window.setWidth(window.getMinWidth());
                window.setHeight(window.getMinHeight());
                return null;
            });
            await(() -> window.getScene().getWidth() < 650);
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
            for (int width : new int[]{760, 746, 734, 732, 730, 716, 700, 732, 760}) {
                resizeContent(window, width, 550);
                runOnFxThread(() -> {
                    assertDashboardAt(window.getScene(), width < 731 ? 1 : 2);
                    return null;
                });
            }
            runOnFxThread(() -> {
                for (int[] resolution : new int[][]{{2560, 1440}, {3840, 2160}}) {
                    Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
            assertTrue(table.lookupAll(".species-value").stream().filter(Text.class::isInstance)
                    .map(Text.class::cast).anyMatch(cell -> "No especificada".equals(cell.getText())));
            ((Button) scene.lookup("#clear")).fire();
            ((ComboBox<Integer>) scene.lookup("#pageSize")).setValue(5);
            return null;
        });
        await(() -> resultCount(scene).equals("1–5 de 50 resultados"));
        for (int[] size : new int[][]{{800, 600}, {1024, 768}, {1280, 720}, {1366, 768}, {1920, 1080}}) {
            resizeContent(window, size[0], size[1]);
            runOnFxThread(() -> {
                assertStudentLayout(scene, table);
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
            return new Robot();
        });
        for (String selector : new String[]{"#page", "#pageSize"}) {
            var combo = runOnFxThread(() -> (ComboBox<?>) scene.lookup(selector));
            runOnFxThread(() -> {
                assertStudentLayout(scene, table);
                assertComboFrame(combo);
                combo.requestFocus();
                if ("#page".equals(selector)) {
                    robot.keyType(KeyCode.F4);
                } else {
                    robot.mouseMove(combo.localToScreen(combo.getWidth() - 12, combo.getHeight() / 2));
                    robot.mouseClick(MouseButton.PRIMARY);
                }
                return null;
            });
            await(combo::isShowing);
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
        runOnFxThread(() -> {
            var row = studentRow(table, 0);
            robot.mouseMove(row.localToScreen(50, row.getHeight() / 2));
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        await(() -> first.equals(table.getSelectionModel().getSelectedItem()));
        runOnFxThread(() -> {
            robot.keyType(KeyCode.DOWN);
            return null;
        });
        await(() -> second.equals(table.getSelectionModel().getSelectedItem()));
        runOnFxThread(() -> {
            assertEquals(1, table.getSelectionModel().getSelectedItems().size());
            var row = studentRow(table, 1);
            robot.mouseMove(row.localToScreen(50, row.getHeight() / 2));
            robot.mouseClick(MouseButton.PRIMARY);
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        await(() -> detailShows(scene, second.nombre()));
        runOnFxThread(() -> {
            assertEquals(second.nombre(), ((Label) scene.lookup("#detailName")).getText());
            saveSnapshot(scene, "alumnado-ficha.png");
            ((Button) scene.lookup("#back")).fire();
            scene.getRoot().layout();
            var row = studentRow(table, 0);
            for (String label : new String[]{"Editar miembro", "Eliminar miembro", "Consultar ficha"}) {
                var button = row.lookupAll(".button").stream().map(Button.class::cast)
                        .filter(node -> label.equals(node.getAccessibleText())).findFirst().orElseThrow();
                button.fire();
                if ("Editar miembro".equals(label)) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertEquals(first.nombre(), ((javafx.scene.control.TextField) scene.lookup("#studentName")).getText());
                    ((Button) scene.lookup("#cancelStudent")).fire();
                    scene.getRoot().layout();
                    row = studentRow(table, 0);
                } else if ("Eliminar miembro".equals(label)) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    assertTrue(scene.lookup("#confirmOperation").isVisible());
                    ((Button) scene.lookup("#cancelConfirmation")).fire();
                    scene.getRoot().layout();
                    row = studentRow(table, 0);
                }
            }
            return null;
        });
        await(() -> detailShows(scene, first.nombre()));
        runOnFxThread(() -> {
            ((Button) scene.lookup("#back")).fire();
            return null;
        });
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
            assertEquals(java.util.List.of("Datos personales", "Magia (XML)"),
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
            return null;
        });
        resizeContent(window, 640, 480);
        runOnFxThread(() -> {
            tabs.getSelectionModel().selectFirst();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            assertEquals(1, ((GridPane) scene.lookup("#personal")).getColumnCount());
            assertEquals(2, tabs.lookupAll(".tab").size());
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
            assertEquals("NINO QUE VIVIO", ((TextField) scene.lookup("#search")).getText());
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
            ((TextField) scene.lookup("#search")).setText("Hermy");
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
                var response = "{\"items\":[],\"page\":1,\"size\":10,\"total\":0,\"total_pages\":0}"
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
                Parent root = FXMLLoader.load(AnuarioApp.class.getResource("ui/shell.fxml"));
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
            window.getScene().lookup("#shell").addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicks.incrementAndGet());
            return new Robot();
        });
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
            await(button::isHover);
            runOnFxThread(() -> {
                button.applyCss();
                assertEquals(Color.web(id.equals("close") ? "#A24F41" : "#70563A"),
                        button.getBackground().getFills().getFirst().getFill());
                if (id.equals("close")) {
                    saveSnapshot(window.getScene(), "dashboard-caption-hover.png");
                }
                robot.mousePress(MouseButton.PRIMARY);
                return null;
            });
            try {
                await(button::isPressed);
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
        var prior = runOnFxThread(() -> new Rectangle2D(window.getX(), window.getY(), window.getWidth(), window.getHeight()));
        var screen = runOnFxThread(() -> Screen.getScreensForRectangle(prior).getFirst().getBounds());
        runOnFxThread(() -> {
            new Robot().keyType(KeyCode.F11);
            return null;
        });
        await(() -> window.isFullScreen() && Math.abs(window.getScene().getHeight() - screen.getHeight()) < 1);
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
        await(() -> !window.isFullScreen() && Math.abs(window.getScene().getHeight() - prior.getHeight()) < 1);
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
            window.setWidth(width + window.getWidth() - window.getScene().getWidth());
            window.setHeight(height + captionHeight + window.getHeight() - window.getScene().getHeight());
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
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (runOnFxThread(condition)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("La ventana no alcanzó el estado esperado");
    }

    private void saveSnapshot(Scene scene, String filename) throws Exception {
        saveImage(scene.snapshot(null), filename);
    }

    private void saveImage(WritableImage snapshot, String filename) throws Exception {
        int width = (int) snapshot.getWidth();
        int height = (int) snapshot.getHeight();
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var pixels = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
        snapshot.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        ImageIO.write(image, "png", Path.of("target", filename).toFile());
    }

    private <T> T runOnFxThread(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
