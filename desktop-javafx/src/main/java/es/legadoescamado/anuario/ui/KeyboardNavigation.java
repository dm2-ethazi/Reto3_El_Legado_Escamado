package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;

/** Coordina los atajos de ventana con las teclas que necesitan los diálogos y los campos de edición. */
final class KeyboardNavigation {
    private static final List<String> HELP = List.of(
            tr("navegacion_general_tab_y_shift_tab_recorren"),
            tr("personajes_ctrl_n_abre_el_alta_ctrl"),
            tr("formularios_ctrl_s_guarda_con_las_mismas"),
            tr("multimedia_ctrl_d_descarga_desde_el_visor"),
            tr("informes_ctrl_p_abre_informes_pdf_los"),
            tr("informes_y_sincronizacion_alt_y_despues_hv"));

    private final Stage stage;
    private final Scene scene;
    private final ShellController shell;
    private final KeyTips tips;
    private final EnumSet<KeyCode> captured = EnumSet.noneOf(KeyCode.class);
    private boolean altHeld, altAlone;
    private KeyCode tipKey;
    private double mouseX = Double.NaN, mouseY = Double.NaN;

    KeyboardNavigation(Stage stage, ShellController shell) {
        this.stage = stage;
        this.shell = shell;
        scene = stage.getScene();
        tips = new KeyTips(scene);
        scene.addEventFilter(KeyEvent.ANY, this::handle);
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> mouseInput());
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> mouseInput());
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            double x = event.getScreenX(), y = event.getScreenY();
            if (Math.hypot(x - mouseX, y - mouseY) >= 1) mouseInput();
            mouseX = x;
            mouseY = y;
        });
        scene.addEventFilter(ScrollEvent.SCROLL, event -> mouseInput());
        stage.focusedProperty().addListener((property, before, focused) -> {
            if (!focused) {
                altHeld = altAlone = false;
                captured.clear();
                tipKey = null;
                tips.hide();
            }
        });
    }

    static void showHelp(Node owner) {
        ConfirmationDialog.keyboardHelp(owner, HELP);
    }

    private void mouseInput() {
        altAlone = false;
        tips.hide();
    }

    private void handle(KeyEvent event) {
        var type = event.getEventType();
        var key = event.getCode();
        if (type == KeyEvent.KEY_TYPED) {
            if (tips.active() || tipKey != null) event.consume();
            return;
        }
        boolean pressed = type == KeyEvent.KEY_PRESSED;
        if (key == KeyCode.ALT) {
            if (pressed) {
                if (!altHeld) {
                    altHeld = true;
                    altAlone = !event.isControlDown() && !event.isMetaDown() && !event.isShiftDown();
                }
            } else {
                if (altHeld && altAlone && !popupOpen() && !ConfirmationDialog.isOpen(scene)) {
                    tips.toggle();
                    event.consume();
                }
                altHeld = altAlone = false;
            }
            return;
        }
        if (altHeld) altAlone = false;
        if (!pressed && key == tipKey) {
            tipKey = null;
            event.consume();
            return;
        }
        if (pressed ? captured.contains(key) : captured.remove(key)) {
            if (!pressed && key == KeyCode.F11 && fullscreenAvailable() && !popupOpen()) {
                stage.setFullScreen(!stage.isFullScreen());
            }
            event.consume();
            return;
        }
        if (popupOpen() || event.isAltDown() || event.isMetaDown()) return;
        boolean modal = ConfirmationDialog.isOpen(scene);
        if (modal || event.isControlDown() || key == KeyCode.F1 || key == KeyCode.F11) tips.hide();
        if (tips.active()) {
            if (key == KeyCode.ESCAPE && pressed) {
                tips.hide();
                captured.add(key);
            } else if (pressed && !event.isControlDown() && key != tipKey) {
                tipKey = key;
                tips.type(key);
            }
            event.consume();
            return;
        }
        if (key == KeyCode.F11 && !event.isControlDown() && !event.isShiftDown()) {
            if (pressed) captured.add(key);
            else if (fullscreenAvailable()) stage.setFullScreen(!stage.isFullScreen());
            event.consume();
            return;
        }
        if (!pressed || event.isShiftDown()) return;
        if (key == KeyCode.ESCAPE && !event.isControlDown()) {
            capture(event, escape());
        } else if (!modal) {
            capture(event, event.isControlDown() ? controlShortcut(key) : shortcut(event));
        }
    }

    private boolean popupOpen() {
        return Window.getWindows().stream().anyMatch(window -> window.isShowing() && window instanceof PopupWindow popup
                && popup.getOwnerWindow() == stage && !(window instanceof Tooltip));
    }

    private boolean fullscreenAvailable() {
        return !ConfirmationDialog.isOpen(scene) || scene.lookup("#videoPresentation") == null;
    }

    private void capture(KeyEvent event, boolean handled) {
        if (handled) {
            captured.add(event.getCode());
            event.consume();
        }
    }

    private boolean escape() {
        if (ConfirmationDialog.dismiss(scene) || shell.closeMediaViewer()) return true;
        if (stage.isFullScreen()) {
            stage.setFullScreen(false);
            return true;
        }
        return press("cancelStudent", "cancelMagic", "cancelLocation", "cancel", "back");
    }

    private boolean controlShortcut(KeyCode key) {
        return switch (key) {
            case N -> press("create") || shell.createFromHome();
            case E -> press("edit") || shell.editSelectedMember();
            case F -> press("search", "personName", "listingName") || shell.openMemberSearch();
            case S -> press("saveStudent", "saveMagic", "saveLocation", "saveApiSettings");
            case R -> shell.refreshActivePage();
            case P -> press("reports-nav");
            case D -> shell.downloadFromViewer();
            default -> false;
        };
    }

    private boolean shortcut(KeyEvent event) {
        return switch (event.getCode()) {
            case F1 -> {
                showHelp(scene.getRoot());
                yield true;
            }
            case F5 -> shell.refreshActivePage();
            case DELETE -> deleteSelection();
            case ENTER -> {
                if (event.getTarget() instanceof ButtonBase button) {
                    button.fire();
                    yield true;
                }
                yield false;
            }
            default -> false;
        };
    }

    private boolean deleteSelection() {
        Node focus = scene.getFocusOwner();
        if (ancestor(focus, node -> node instanceof TextInputControl
                || node instanceof ComboBoxBase<?> combo && combo.isEditable()) != null) return false;
        Node card = ancestor(focus, node -> node.getStyleClass().contains("media-card"));
        if (card != null) return KeyTips.activate(card.lookup(".media-delete-action"));
        if (focus instanceof ButtonBase && focus.getStyleClass().contains("magic-danger")) {
            return KeyTips.activate(focus);
        }
        return shell.deleteViewerItem() || press("deleteMember", "deleteLocation") || shell.deleteSelectedMember();
    }

    private boolean press(String... ids) {
        for (String id : ids) {
            for (Node node : scene.getRoot().lookupAll("#" + id)) {
                if (KeyTips.activate(node)) return true;
            }
        }
        return false;
    }

    private static Node ancestor(Node node, Predicate<Node> test) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (test.test(current)) return current;
        }
        return null;
    }
}
