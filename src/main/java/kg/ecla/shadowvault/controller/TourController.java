package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.function.Consumer;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.QuadCurve;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.util.Duration;
import kg.ecla.shadowvault.model.Preferences.Motion;

final class TourController implements AutoCloseable {
    record Step(Node target, String action, String title, String body) {}

    @FXML private Pane tourLayer, tourShade, pointer;
    @FXML private QuadCurve tourArrow;
    @FXML private Polyline arrowHead;
    @FXML private VBox tourCard;
    @FXML private HBox progress;
    @FXML private Label tourStep, tourTitle, tourBody;
    @FXML private Button tourNext, tourBack, tourSpot;
    private final List<Step> steps;
    private final Consumer<Node> onFinish;
    private final Motion motion;
    private final Runnable align = this::position;
    private Scene scene;
    private Runnable restoreScroll = () -> {};
    private Animation entrance, arrowEntrance;
    private int step;
    private Bounds lastTarget;
    private double lastWidth, lastHeight, lastCardHeight;

    TourController(List<Step> steps, Motion motion, Consumer<Node> onFinish) {
        this.steps = steps;
        this.motion = motion;
        this.onFinish = onFinish;
    }

    static List<Step> steps(Button login, Node search, Button items, Button notes, Button categories,
                            Button generator, Button backup, Button lock) {
        return List.of(
                login == null
                        ? new Step(items, "Open All items", "Your password manager",
                                "Shadow Vault keeps passwords and private notes on this device. Open All items to add a login.")
                        : new Step(login, "Open a new login", "Save your first login",
                                "Shadow Vault keeps passwords and notes on this device. Click New login to save an account, or choose Next to explore."),
                new Step(notes, "Open Secure notes", "Keep private notes",
                        "Use New note for recovery codes or other private text. Find your notes here, separate from website logins."),
                search == null
                        ? new Step(categories, "Open Categories", "Group related items",
                                "Organize work and personal items in Categories. Press Ctrl+F to search your vault.")
                        : new Step(search, "Start a search", "Find an item",
                                "Press Ctrl+F to search by title or website. Use Categories in the sidebar to group related items."),
                new Step(generator, "Open Generator", "Create a strong password",
                        "Generator makes a fresh password for each account. Security center helps you spot weak or repeated passwords."),
                new Step(backup, "Open Backup & restore", "Keep a backup",
                        "Your vault stays on this device. Save a copy somewhere safe before moving to another computer."),
                new Step(lock, "Lock the vault", "Lock when you step away",
                        "Click the lock or press Ctrl+L to sign out. You’ll need your master password to get back in."));
    }

    void onClose(Runnable restoreScroll) { this.restoreScroll = restoreScroll; }

    @FXML private void initialize() {
        for (int i = 0; i < steps.size(); i++) {
            var mark = new Region();
            mark.getStyleClass().add("tour-mark");
            progress.getChildren().add(mark);
        }
        tourNext.setContentDisplay(ContentDisplay.RIGHT);
        tourBack.setGraphic(Glyph.BACK.icon());
        tourSpot.setTooltip(new Tooltip());
        tourLayer.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.isAltDown()) return;
            if (e.isShortcutDown()) {
                if (e.getCode() == KeyCode.F && steps.get(step).target() instanceof TextField) {
                    e.consume();
                    tryAction();
                }
                return;
            }
            if (e.getCode() == KeyCode.LEFT) back();
            else if (e.getCode() == KeyCode.RIGHT) next();
            else return;
            e.consume();
        });
    }

    void focus() {
        scene = tourLayer.getScene();
        scene.addPostLayoutPulseListener(align);
        render();
    }

    @FXML private void next() {
        if (step == steps.size() - 1) finish();
        else {
            step++;
            render();
        }
    }

    @FXML private void back() {
        if (step == 0) return;
        step--;
        render();
    }

    @FXML private void finish() { onFinish.accept(null); }
    @FXML private void tryAction() {
        Node target = steps.get(step).target();
        if (target instanceof TextField) restoreScroll = () -> {};
        onFinish.accept(target);
    }

    private void render() {
        var current = steps.get(step);
        tourStep.setText("Step " + (step + 1) + " of " + steps.size());
        tourTitle.setText(current.title());
        tourBody.setText(current.body());
        tourSpot.setAccessibleText(current.action() + " and end tour");
        tourSpot.getTooltip().setText(tourSpot.getAccessibleText());
        for (int i = 0; i < steps.size(); i++) {
            var mark = progress.getChildren().get(i);
            mark.getStyleClass().remove("filled");
            if (i <= step) mark.getStyleClass().add("filled");
        }
        tourBack.setVisible(step > 0);
        boolean last = step == steps.size() - 1;
        tourNext.setText(last ? "Done" : "Next");
        tourNext.setGraphic((last ? Glyph.CHECK : Glyph.NEXT).icon());
        tourNext.setAccessibleHelp(tourStep.getText() + ". " + current.title() + ". " + current.body());
        lastTarget = null;
        tourLayer.requestLayout();
        tourNext.requestFocus();
        entrance = Appearance.enter(tourCard, motion, 0, 6);
        drawPointer();
    }

    private void drawPointer() {
        if (arrowEntrance != null) arrowEntrance.stop();
        if (motion != Motion.GLIDE) {
            arrowEntrance = Appearance.enter(pointer, motion, 0, 0);
            return;
        }
        // One dash longer than the connector lets the line draw from the card towards the control.
        tourArrow.getStrokeDashArray().setAll(200.0, 200.0);
        arrowEntrance = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(tourArrow.strokeDashOffsetProperty(), 200),
                        new KeyValue(arrowHead.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(155), new KeyValue(arrowHead.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(190), new KeyValue(tourArrow.strokeDashOffsetProperty(), 0, Interpolator.EASE_OUT)),
                new KeyFrame(Duration.millis(215), new KeyValue(arrowHead.opacityProperty(), 1)));
        arrowEntrance.play();
    }

    // Follow the real control through window resizing, sidebar collapse and page transitions.
    private void position() {
        var target = steps.get(step).target();
        double w = tourLayer.getWidth(), h = tourLayer.getHeight();
        if (target.getScene() != scene || w <= 0 || h <= 0) return;
        var b = tourLayer.sceneToLocal(target.localToScene(target.getLayoutBounds()));
        double cw = Math.min(374, w - 32);
        double ch = Math.ceil(tourCard.prefHeight(cw));
        if (b.equals(lastTarget) && w == lastWidth && h == lastHeight && ch == lastCardHeight) return;
        lastTarget = b;
        lastWidth = w;
        lastHeight = h;
        lastCardHeight = ch;
        double x = Math.max(3, b.getMinX() - 5), y = Math.max(3, b.getMinY() - 5);
        double right = Math.min(w - 3, b.getMaxX() + 5), bottom = Math.min(h - 3, b.getMaxY() + 5);
        double cx = (x + right) / 2, cy = (y + bottom) / 2;
        var hole = new Rectangle(x, y, right - x, bottom - y);
        hole.setArcWidth(24);
        hole.setArcHeight(24);
        var shade = Shape.subtract(new Rectangle(w, h), hole);
        shade.getStyleClass().add("tour-shade");
        tourShade.getChildren().setAll(shade);
        shade.applyCss();
        tourSpot.resizeRelocate(x, y, right - x, bottom - y);
        if (right + 90 + cw <= w - 16) {
            double top = Math.clamp(cy - ch * .48, 16, h - ch - 16);
            double left = right + 90;
            tourCard.resizeRelocate(left, top, cw, ch);
            double fromY = Math.clamp(cy + (cy > h / 2 ? -32 : 32), top + 28, top + ch - 28);
            arrow(left - 9, fromY, right + 53, cy, right + 9, cy);
        } else {
            double left = Math.clamp(cx - cw * .5, 16, w - cw - 16);
            double top = bottom + 80;
            tourCard.resizeRelocate(left, top, cw, ch);
            double fromX = Math.clamp(cx - 52, left + 34, left + cw - 34);
            arrow(fromX, top - 9, cx, bottom + 54, cx, bottom + 9);
        }
    }

    private void arrow(double x, double y, double bendX, double bendY, double tipX, double tipY) {
        tourArrow.setStartX(x);
        tourArrow.setStartY(y);
        tourArrow.setControlX(bendX);
        tourArrow.setControlY(bendY);
        tourArrow.setEndX(tipX);
        tourArrow.setEndY(tipY);
        double angle = Math.atan2(bendY - tipY, bendX - tipX);
        double dx = Math.cos(angle), dy = Math.sin(angle);
        arrowHead.getPoints().setAll(tipX + 11*dx - 8*dy, tipY + 11*dy + 8*dx,
                tipX, tipY, tipX + 11*dx + 8*dy, tipY + 11*dy - 8*dx);
    }

    @Override public void close() {
        if (scene != null) scene.removePostLayoutPulseListener(align);
        restoreScroll.run();
        if (entrance != null) entrance.stop();
        if (arrowEntrance != null) arrowEntrance.stop();
    }
}
