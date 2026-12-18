package es.legadoescamado.anuario.ui;

import es.legadoescamado.anuario.characters.CharacterProfile.House;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Pane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Asigna secuencias de teclas a los controles visibles y dibuja las pistas en una capa que no altera el diseño. */
final class KeyTips {
    private static final Map<String, String> NAVIGATION = bindings("""
            I:home-nav P:students-nav M:media-nav R:reports-nav S:sync-nav C:settings-nav A:about-nav
            """);
    private static final Map<String, String> CONTROLS = bindings("""
            HY:keyboardHelp HC:refreshConnection HU:updateYearbook HB:importPotter HV:exportCsv
            NU:create BU:search TB:table LF:clear FR:roleFilter FC:houseFilter FE:speciesFilter FA:applySpeciesFilter
            OP:previous ON:next OG:page OT:pageSize
            GU:saveStudent QC:cancelStudent FN:studentName FD:confirmedBirthDate FQ:clearBirthDate
            NA:nationalityOptions NN:addNationality
            ED:edit EL:deleteMember VL:back FP:report
            YI:individualType YL:listingType GB:listing GI:individual EX:export
            YB:personName YQ:searchPerson YR:personResults LB:listingName LR:resetFilters YC:cancel
            HI:language HF:apiUrl HP:testApiConnection HG:saveApiSettings HD:restoreApiSettings
            WF:changeProfilePhoto WI:addImage WV:addVideo VM:viewRemotePortrait VP:viewProfileMedia WE:deleteProfilePhoto
            DD:downloadMedia VC:closeMediaViewer ZA:zoomMedia ZE:zoomOutMedia ZR:fitImage
            VA:previousImage VS:nextImage
            VR:playVideo VI:restartVideo VU:muteVideo VF:fullscreenVideo VG:mediaSeek VW:mediaVolume
            VX:exitVideoPresentation
            XD:documentAction XG:saveMagic XC:cancelMagic XP:addPatronus
            XE:editPatronus XB:deletePatronus XV:addWand XH:addHistory
            XT:editHistory XZ:deleteHistory XR:refreshMagic
            UA:addLocation UE:editLocation UB:deleteLocation UG:saveLocation UC:cancelLocation
            UO:openLocation UM:expandLocationMap UQ:copyLocation
            """);
    private static final Map<String, String> TABS = Map.of(
            "personalTab", "TP", "magicTab", "TX", "mediaTab", "TM", "locationTab", "TU");

    private record Tip(Node target, Runnable action, boolean keepOpen) {}

    private final Scene scene;
    private final ConfirmationDialog root;
    private final Pane layer = new Pane();
    private final Runnable layout = this::refresh;
    private final Map<String, Label> labels = new LinkedHashMap<>();
    private final Map<String, Tip> tips = new LinkedHashMap<>();
    private String prefix = "";
    private boolean active;

    KeyTips(Scene scene) {
        this.scene = scene;
        root = (ConfirmationDialog) scene.getRoot();
        layer.setId("keyTips");
        layer.setManaged(false);
        layer.setMouseTransparent(true);
    }

    boolean active() { return active; }

    void toggle() {
        if (active) {
            hide();
        } else {
            active = true;
            root.getChildren().add(layer);
            scene.addPostLayoutPulseListener(layout);
            refresh();
        }
    }

    void hide() {
        if (!active) return;
        active = false;
        prefix = "";
        scene.removePostLayoutPulseListener(layout);
        root.getChildren().remove(layer);
        tips.clear();
        labels.clear();
        layer.getChildren().clear();
    }

    void type(KeyCode key) {
        String letter = key.getName().toUpperCase(Locale.ROOT);
        if (key.isKeypadKey() && key.isDigitKey()) letter = letter.substring(letter.length() - 1);
        if (letter.length() != 1 || !(key.isLetterKey() || key.isDigitKey())) return;
        String candidate = prefix + letter;
        Tip match = tips.get(candidate);
        Label indicator = labels.get(candidate);
        if (match != null && indicator != null && indicator.isVisible() && inView(match.target())) {
            prefix = "";
            if (!match.keepOpen()) hide();
            match.action().run();
        } else {
            prefix = tips.keySet().stream().anyMatch(code -> code.startsWith(candidate)) ? candidate : "";
        }
        if (active) refresh();
    }

    private void refresh() {
        if (ConfirmationDialog.isOpen(scene)) {
            hide();
            return;
        }
        if (root.getChildren().getLast() != layer) layer.toFront();
        tips.clear();
        var visible = new HashMap<String, Node>();
        collectControls(root, visible);
        fixed(NAVIGATION, visible, true);
        fixed(CONTROLS, visible, false);
        memberFilters();
        memberRows();
        tabs();
        numbered(".media-preview-action", "V");
        numbered(".media-card-download", "D");
        numbered(".media-delete-action", "E");
        numbered(".magic-wand-edit", "J");
        numbered(".magic-wand-delete", "K");
        labels.keySet().removeIf(code -> {
            if (tips.containsKey(code) && code.startsWith(prefix)) return false;
            layer.getChildren().remove(labels.get(code));
            return true;
        });
        var used = new ArrayList<Bounds>();
        tips.forEach((code, tip) -> {
            if (!code.startsWith(prefix)) return;
            Label label = labels.computeIfAbsent(code, key -> {
                var created = new Label();
                created.setManaged(false);
                created.getStyleClass().add("key-tip");
                layer.getChildren().add(created);
                return created;
            });
            label.setText(code.substring(prefix.length()));
            label.applyCss();
            label.autosize();
            position(label, tip.target(), used);
        });
    }

    private static Map<String, String> bindings(String text) {
        var result = new LinkedHashMap<String, String>();
        for (String item : text.strip().split("\\s+")) {
            String[] entry = item.split(":");
            result.put(entry[1], entry[0]);
        }
        return result;
    }

    private void collectControls(Node node, Map<String, Node> visible) {
        if (node == layer || !node.isVisible() || node.isDisabled()) return;
        if (node instanceof Control && (NAVIGATION.containsKey(node.getId()) || CONTROLS.containsKey(node.getId())) && inView(node)) {
            visible.putIfAbsent(node.getId(), node);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) collectControls(child, visible);
        }
    }

    private void fixed(Map<String, String> bindings, Map<String, Node> visible, boolean keepOpen) {
        bindings.forEach((id, code) -> {
            Node target = visible.get(id);
            add(code, target, () -> activate(target), keepOpen || id.equals("listingType") || id.equals("individualType"));
        });
    }

    private void memberFilters() {
        if (!inView(root.lookup("#houses"))) return;
        for (Node target : ordered(".house-filter")) {
            String code = target.getUserData() instanceof House house ? switch (house) {
                case GRYFFINDOR -> "FG";
                case SLYTHERIN -> "FS";
                case RAVENCLAW -> "FV";
                case HUFFLEPUFF -> "FH";
                default -> "FT";
            } : "FT";
            add(code, target, () -> activate(target), false);
        }
    }

    private void memberRows() {
        if (!(root.lookup("#table") instanceof TableView<?> table) || !inView(table)) return;
        int selected = table.getSelectionModel().getSelectedIndex();
        for (Node node : table.lookupAll(".table-row-cell")) {
            if (!(node instanceof TableRow<?> row) || row.getIndex() != selected || row.isEmpty()) continue;
            addRowAction("TV", row, ".member-view");
            addRowAction("ED", row, ".member-edit");
            addRowAction("EL", row, ".member-delete");
        }
    }

    private void addRowAction(String code, TableRow<?> row, String selector) {
        Node button = row.lookup(selector);
        add(code, button, () -> activate(button), false);
    }

    private void tabs() {
        if (!(root.lookup("#detailTabs") instanceof TabPane pane) || !inView(pane)) return;
        for (var tab : pane.getTabs()) {
            Node header = pane.lookup("#" + tab.getId());
            String code = TABS.get(tab.getId());
            if (code != null && !tab.isDisable()) add(code, header, () -> {
                pane.getSelectionModel().select(tab);
                pane.requestFocus();
            }, true);
        }
    }

    private void numbered(String selector, String stem) {
        var items = ordered(selector);
        int digits = Integer.toString(items.size()).length();
        for (int i = 0; i < items.size(); i++) {
            Node target = items.get(i);
            String number = Integer.toString(i + 1);
            String suffix = "0".repeat(digits - number.length()) + number;
            add(stem + suffix, target, () -> activate(target), false);
        }
    }

    private List<Node> ordered(String selector) {
        return root.lookupAll(selector).stream().filter(this::inView)
                .sorted(Comparator.comparingDouble((Node node) -> visibleBounds(node).getMinY())
                        .thenComparingDouble(node -> visibleBounds(node).getMinX())).toList();
    }

    private void add(String code, Node target, Runnable action, boolean keepOpen) {
        if (inView(target)) tips.putIfAbsent(code, new Tip(target, action, keepOpen));
    }

    private boolean inView(Node node) { return usable(node) && visibleBounds(node) != null; }

    private Bounds visibleBounds(Node node) {
        Bounds bounds = node.localToScene(node.getLayoutBounds());
        double x = Math.max(0, bounds.getMinX()), y = Math.max(0, bounds.getMinY());
        double right = Math.min(scene.getWidth(), bounds.getMaxX());
        double bottom = Math.min(scene.getHeight(), bounds.getMaxY());
        for (Node ancestor = node; ancestor != null; ancestor = ancestor.getParent()) {
            if (ancestor.getClip() == null) continue;
            Bounds clip = ancestor.localToScene(ancestor.getClip().getBoundsInParent());
            x = Math.max(x, clip.getMinX());
            y = Math.max(y, clip.getMinY());
            right = Math.min(right, clip.getMaxX());
            bottom = Math.min(bottom, clip.getMaxY());
        }
        return right > x && bottom > y ? new BoundingBox(x, y, right - x, bottom - y) : null;
    }

    private void position(Label label, Node target, List<Bounds> used) {
        Bounds anchor = visibleBounds(target);
        double width = label.getWidth(), height = label.getHeight();
        double limitX = Math.max(2, scene.getWidth() - width - 2);
        double limitY = Math.max(2, scene.getHeight() - height - 2);
        double right = anchor.getMaxX() - width / 2;
        double left = anchor.getMinX() - width / 2;
        double middle = (anchor.getMinX() + anchor.getMaxX() - width) / 2;
        double top = anchor.getMinY() - height / 2;
        double bottom = anchor.getMaxY() - height / 2;
        for (double[] candidate : new double[][]{{right, top}, {left, bottom}, {middle, top}, {right, bottom}}) {
            double x = Math.round(Math.clamp(candidate[0], 2, limitX));
            double y = Math.round(Math.clamp(candidate[1], 2, limitY));
            var spot = new BoundingBox(x, y, width, height);
            if (used.stream().noneMatch(spot::intersects)) {
                label.relocate(x, y);
                label.setVisible(true);
                used.add(spot);
                return;
            }
        }
        label.setVisible(false);
    }

    static boolean usable(Node node) {
        if (node == null || node.getScene() == null || node.isDisabled()) return false;
        for (Node ancestor = node; ancestor != null; ancestor = ancestor.getParent()) {
            if (!ancestor.isVisible()) return false;
        }
        return true;
    }

    static boolean activate(Node node) {
        if (!usable(node)) return false;
        node.requestFocus();
        if (node instanceof ButtonBase button) button.fire();
        else if (node instanceof ComboBoxBase<?> combo) combo.show();
        else if (node instanceof TableView<?> table && table.getSelectionModel().isEmpty()) {
            table.getSelectionModel().selectFirst();
        }
        return true;
    }
}
