package kg.ecla.shadowvault.controller;

import java.util.List;
import javafx.animation.Animation;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.Preferences.Motion;

final class TourController implements AutoCloseable {
    private record Step(String title, String body, String action) {}

    private static final List<Step> STEPS = List.of(
            new Step("Welcome to Shadow Vault",
                    "Save website logins and secure notes in your local vault.",
                    "All items  →  New login or New note"),
            new Step("Organize your vault",
                    "Use + to create a category. Right-click to pin, rename or delete it. Its items stay in Uncategorized.",
                    "Categories  →  +"),
            new Step("Create and review passwords",
                    "Generate a password when you add a login. Review short and reused passwords in Security Center.",
                    "Generator  ·  Security Center"),
            new Step("Keep a backup",
                    "Save a copy before moving devices or reinstalling. To open a restored vault, use the account and master password from the backup.",
                    "Backup & Restore  →  Create backup"));

    @FXML private VBox tourContent;
    @FXML private Label tourStep, tourTitle, tourBody, tourAction;
    @FXML private Button tourNext, tourBack;
    private final Runnable onFinish;
    private int step;
    private Animation transition;
    private final Motion motion;

    TourController(Motion motion, Runnable onFinish) {
        this.motion = motion;
        this.onFinish = onFinish;
    }

    @FXML private void initialize() { render(1); }

    void focus() { tourNext.requestFocus(); }

    @FXML private void next() {
        if (step == STEPS.size() - 1) finish();
        else {
            step++;
            render(1);
        }
    }

    @FXML private void back() {
        if (step == 0) return;
        step--;
        render(-1);
        if (step == 0) focus();
    }

    @FXML private void finish() { onFinish.run(); }

    private void render(int direction) {
        close();
        var current = STEPS.get(step);
        tourStep.setText("Step " + (step + 1) + " of " + STEPS.size());
        tourTitle.setText(current.title());
        tourBody.setText(current.body());
        tourAction.setText(current.action());
        tourBack.setDisable(step == 0);
        tourNext.setText(step == STEPS.size() - 1 ? "Done" : "Next");
        transition = Appearance.enter(tourContent, motion, direction * 14, 0);
    }

    @Override public void close() {
        if (transition != null) transition.stop();
    }
}
