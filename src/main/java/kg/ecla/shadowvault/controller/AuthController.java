package kg.ecla.shadowvault.controller;

import java.util.Arrays;
import java.util.Map;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.animation.KeyValue;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.util.Duration;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.service.AuthService;

final class AuthController {
    @FXML private StackPane poster, lockMark;
    @FXML private VBox form, confirmGroup;
    @FXML private Label heading, subtitle, message, hint;
    @FXML private Label usernameMark, passwordMark, confirmationMark, capsWarning;
    @FXML private TextField username;
    @FXML private PasswordField password, confirmation;
    @FXML private Button submit;
    private final AppContext context;
    private final Navigator navigator;
    private final Tasks tasks;
    private final boolean registering;
    private final String newOwner;
    private final Timeline timer = new Timeline(new KeyFrame(Duration.millis(250), e -> tick()));
    private Timeline shake;
    private long lockedUntil;
    private Map<String, Control> fields;
    private boolean busy;

    AuthController(AppContext context, Navigator navigator, AuthService.Status status, String newOwner) {
        this.context = context;
        this.navigator = navigator;
        this.newOwner = newOwner;
        tasks = new Tasks(context, () -> true);
        registering = !status.registered();
        lockedUntil = status.lockedUntil();
    }

    @FXML private void initialize() {
        fields = Map.of("username", username, "password", password, "confirmation", confirmation);
        usernameMark.setGraphic(Glyph.PERSON.icon());
        passwordMark.setGraphic(Glyph.KEY.icon());
        confirmationMark.setGraphic(Glyph.SHIELD.icon());
        submit.setGraphic(Glyph.NEXT.icon());
        submit.setContentDisplay(ContentDisplay.RIGHT);
        hint.setGraphic(Glyph.SHIELD.icon());
        password.focusedProperty().addListener((_, _, _) -> updateCapsWarning());
        confirmation.focusedProperty().addListener((_, _, _) -> updateCapsWarning());
        form.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.CAPS) updateCapsWarning();
        });
        var prefs = context.preferences.current();
        var art = new Landscape(Landscape.Size.POSTER, prefs.theme(), false);
        poster.getChildren().addFirst(art);
        art.live(prefs);
        if (prefs.liveScenery() && prefs.motion() == kg.ecla.shadowvault.model.Preferences.Motion.GLIDE) {
            Platform.runLater(art::shootingStar);
        }
        Appearance.enter(form, prefs.motion(), 0, 16);
        lockMark.getChildren().add((registering ? Glyph.SHIELD : Glyph.LOCK).icon());
        if (prefs.motion() == kg.ecla.shadowvault.model.Preferences.Motion.GLIDE) {
            var turn = new javafx.animation.RotateTransition(Duration.millis(510), lockMark);
            turn.setFromAngle(-20);
            turn.setToAngle(0);
            turn.setInterpolator(javafx.animation.Interpolator.SPLINE(.2, .85, .3, 1));
            turn.play();
        }
        Appearance.enter(lockMark, prefs.motion(), 0, -10);
        heading.setText(registering ? "Create your vault" : "Welcome back");
        subtitle.setText(registering ? "Set up your private vault on this device." : "Your vault is locked. Sign in to continue.");
        confirmGroup.setManaged(registering);
        confirmGroup.setVisible(registering);
        password.setPromptText(registering ? "At least 8 characters" : "Enter your master password");
        hint.setText(registering ? "Keep your master password safe. It cannot be recovered."
                : "Your vault stays on this device.");
        username.setText(newOwner);
        if (!newOwner.isEmpty()) {
            message.setText("Account created. Sign in to continue.");
            message.getStyleClass().add("success");
        }
        timer.setCycleCount(Timeline.INDEFINITE);
        busy(false);
        if (lockedUntil > 0) {
            tick();
            if (lockedUntil > 0) timer.play();
        }
        Platform.runLater(() -> (newOwner.isEmpty() ? username : password).requestFocus());
    }

    private void updateCapsWarning() {
        capsWarning.setVisible((password.isFocused() || confirmation.isFocused())
                && Platform.isKeyLocked(KeyCode.CAPS).orElse(false));
    }

    private void tick() {
        long remaining = lockedUntil - context.clock.millis();
        if (remaining <= 0) {
            timer.stop();
            lockedUntil = 0;
            message.setText("");
            busy(false);
            password.requestFocus();
        } else {
            form.setDisable(true);
            message.setText("Too many attempts. Try again in " + ((remaining + 999) / 1000) + " s.");
        }
    }

    private void busy(boolean value) {
        busy = value;
        form.setDisable(value);
        submit.setText(registering ? (value ? "Creating vault…" : "Create account")
                : (value ? "Unlocking…" : "Unlock vault"));
    }

    @FXML private void submit() {
        if (busy || lockedUntil > 0) return;
        message.getStyleClass().remove("success");
        Forms.reset(fields, message);
        String name = username.getText();
        char[] secret = password.getText().toCharArray();
        char[] repeated = confirmation.getText().toCharArray();
        password.setText("");
        confirmation.setText("");
        busy(true);
        // A submitted authentication job runs its cleanup even if the window closes.
        if (registering) {
            tasks.run(() -> {
                context.auth.register(name, secret, repeated);
                return name.strip();
            }, owner -> navigator.auth(new AuthService.Status(true, 0), owner), this::failed);
        } else {
            Arrays.fill(repeated, '\0');
            tasks.run(() -> context.auth.login(name, secret), result -> {
                if (result.session() != null) {
                    navigator.unlock(result.session());
                    return;
                }
                busy(false);
                lockedUntil = result.lockedUntil();
                if (lockedUntil > 0) {
                    tick();
                    timer.play();
                } else {
                    message.setText("Invalid username or password");
                    password.requestFocus();
                    if (context.preferences.current().motion() == kg.ecla.shadowvault.model.Preferences.Motion.GLIDE) {
                        if (shake != null) shake.stop();
                        var x = form.translateXProperty();
                        shake = new Timeline(new KeyFrame(Duration.ZERO, new KeyValue(x, 0)),
                                new KeyFrame(Duration.millis(55), new KeyValue(x, -5)),
                                new KeyFrame(Duration.millis(120), new KeyValue(x, 4)),
                                new KeyFrame(Duration.millis(170), new KeyValue(x, -2)),
                                new KeyFrame(Duration.millis(220), new KeyValue(x, 0)));
                        shake.play();
                    }
                }
            }, this::failed);
        }
    }

    private void failed(Exception e) {
        busy(false);
        Forms.error(fields, message, e);
    }

    void close() {
        if (shake != null) shake.stop();
        timer.stop();
        tasks.detachAuthentication();
        if (username != null) username.setText("");
        if (password != null) password.setText("");
        if (confirmation != null) confirmation.setText("");
    }
}
