package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.CharacterProfile;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.LinkedHashMap;

/** Muestra un diálogo dentro de la escena para compartir los estilos, la escala y el modo de pantalla completa. */
public final class ConfirmationDialog extends StackPane {
    public enum Kind { NORMAL, INFO, WARNING, DESTRUCTIVE }

    record Spec(String title, String message, String icon, CharacterProfile member, List<String> changes,
                Kind kind, String confirmText) {}

    private final Parent background;
    private final LinkedHashMap<Node, Boolean> disabledBefore = new LinkedHashMap<>();
    private StackPane overlay;
    private Runnable dismiss;

    public ConfirmationDialog(Parent background) {
        super(background);
        this.background = background;
        getStylesheets().add(getClass().getResource("css/confirmation.css").toExternalForm());
    }

    public static boolean dismiss(Scene scene) {
        if (!(scene.getRoot() instanceof ConfirmationDialog host) || host.dismiss == null) return false;
        host.dismiss.run();
        return true;
    }

    static boolean isOpen(Scene scene) {
        return scene.getRoot() instanceof ConfirmationDialog host && host.overlay != null;
    }

    void restoreDisabledState(Node node, boolean disabled) {
        if (overlay == null) node.setDisable(disabled);
        else disabledBefore.put(node, disabled);
    }

    static void ask(Node owner, Spec spec, Runnable confirmed) {
        if (owner.getScene().getRoot() instanceof ConfirmationDialog host && host.overlay == null) {
            host.open(spec, confirmed, false);
        }
    }

    /** Muestra un aviso con un único botón y el mismo estilo que las confirmaciones. */
    static void notice(Node owner, String title, String message) {
        if (owner.getScene() != null && owner.getScene().getRoot() instanceof ConfirmationDialog host
                && host.overlay == null) {
            host.open(new Spec(title, message, "warning", null, List.of(), Kind.WARNING, tr("aceptar")),
                    () -> {}, true);
        }
    }

    static void keyboardHelp(Node owner, List<String> groups) {
        if (owner.getScene().getRoot() instanceof ConfirmationDialog host && host.overlay == null) {
            host.open(new Spec(tr("atajos_de_teclado"),
                    tr("pulsa_y_suelta_alt_para_mostrar_las"),
                    "keyboard", null, groups, Kind.INFO, tr("cerrar")), () -> {}, true);
        }
    }

    private void open(Spec spec, Runnable confirmed, boolean acknowledgement) {
        Scene scene = getScene();
        Node previousFocus = scene.getFocusOwner();
        overlay = new StackPane();
        StackPane activeOverlay = overlay;
        overlay.setId("confirmationOverlay");
        overlay.getStyleClass().add("confirmation-overlay");
        var title = label(spec.title());
        title.getStyleClass().add("confirmation-title");
        title.setGraphic(Icons.create(spec.icon(), "confirmation-icon"));
        var close = new Button("", Icons.create("cancel", "confirmation-icon"));
        close.setId("closeConfirmation");
        close.setAccessibleText(tr("cerrar_2") + spec.title());
        close.getStyleClass().add("confirmation-button");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var header = new HBox(title, spacer, close);
        header.setAlignment(Pos.CENTER_LEFT);
        var body = new VBox();
        body.getStyleClass().add("confirmation-body");
        if (spec.member() != null) {
            var member = spec.member();
            var portrait = new StudentPortrait("confirmation-portrait");
            portrait.show(member, StudentPortrait.image(member.fotografia(), 96, member.remoteVersion() == null));
            var name = label(member.nombre());
            name.getStyleClass().add("confirmation-member");
            var identity = new HBox(portrait, new VBox(name, label(member.house().label() + " · " + member.rol())));
            identity.setAlignment(Pos.CENTER_LEFT);
            identity.getStyleClass().add("confirmation-identity");
            body.getChildren().add(identity);
        }
        body.getChildren().add(label(spec.message()));
        for (String change : spec.changes()) {
            if ("keyboard".equals(spec.icon())) {
                var heading = label(change.substring(0, change.indexOf('\n')));
                heading.getStyleClass().add("keyboard-help-heading");
                body.getChildren().addAll(heading, label(change.substring(change.indexOf('\n') + 1)));
            } else body.getChildren().add(label(change));
        }
        var scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        scroll.getStyleClass().addAll("anuario-scroll", "confirmation-scroll");
        var cancel = new Button(tr("cancelar"));
        cancel.setId("cancelConfirmation");
        var confirm = new Button(spec.confirmText());
        confirm.setId("confirmOperation");
        String context = spec.title() + ". " + spec.message();
        if (spec.member() != null) context += tr("miembro") + spec.member().nombre() + ".";
        if (!spec.changes().isEmpty() && !"keyboard".equals(spec.icon())) context += " " + String.join(". ", spec.changes());
        AccessibilitySupport.describe(cancel, context + tr("cancela_sin_aplicar_la_operacion"));
        AccessibilitySupport.describe(confirm, context);
        AccessibilitySupport.describe(close, tr("cierra_sin_aplicar_cambios") + spec.title());
        cancel.getStyleClass().add("confirmation-button");
        confirm.getStyleClass().addAll("confirmation-button", "confirmation-" + spec.kind().name().toLowerCase(java.util.Locale.ROOT));
        var actions = acknowledgement ? new FlowPane(confirm) : new FlowPane(cancel, confirm);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.getStyleClass().add("confirmation-actions");
        var panel = new VBox(header, scroll, actions);
        panel.setAccessibleRole(javafx.scene.AccessibleRole.DIALOG);
        panel.setAccessibleText(spec.title());
        panel.setAccessibleHelp(context);
        panel.getStyleClass().add("confirmation-panel");
        panel.setMaxHeight(Region.USE_PREF_SIZE);
        var scale = ResponsiveLayout.scale(this);
        scroll.prefViewportHeightProperty().bind(Bindings.createDoubleBinding(
                () -> Math.min(body.prefHeight(Math.max(1, scroll.getWidth() - 12 * scale.get())),
                        activeOverlay.getHeight() * 0.62),
                scroll.widthProperty(), body.layoutBoundsProperty(), activeOverlay.heightProperty(), scale));
        overlay.getChildren().add(panel);

        for (Node node : getChildren()) {
            if (node == background || "videoPresentation".equals(node.getId())) {
                disabledBefore.put(node, node.isDisable());
                node.setDisable(true);
            }
        }
        dismiss = () -> {
            getChildren().remove(overlay);
            overlay = null;
            dismiss = null;
            disabledBefore.forEach(Node::setDisable);
            disabledBefore.clear();
            if (previousFocus != null) previousFocus.requestFocus();
        };
        cancel.setOnAction(event -> { if (overlay == activeOverlay) dismiss.run(); });
        close.setOnAction(event -> { if (overlay == activeOverlay) dismiss.run(); });
        confirm.setOnAction(event -> {
            if (overlay != activeOverlay) return;
            confirm.setDisable(true);
            dismiss.run();
            confirmed.run();
        });
        long opened = System.nanoTime();
        // Evita que un doble clic en el control de origen confirme la acción por accidente.
        confirm.addEventFilter(MouseEvent.ANY, event -> {
            if ((event.getEventType() == MouseEvent.MOUSE_PRESSED || event.getEventType() == MouseEvent.MOUSE_RELEASED)
                    && (event.getClickCount() > 1 || System.nanoTime() - opened < 500_000_000L)) event.consume();
        });
        overlay.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                if (scene.getFocusOwner() instanceof Button target) target.fire();
                event.consume();
            }
        });
        getChildren().add(overlay);
        if (acknowledgement) confirm.requestFocus();
        else cancel.requestFocus();
    }

    private static Label label(String text) {
        var label = new Label(text);
        label.setMinWidth(0);
        label.setWrapText(true);
        return label;
    }
}
