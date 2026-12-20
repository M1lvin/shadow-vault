package kg.ecla.shadowvault.controller;

import java.util.Arrays;
import java.util.Map;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.service.AuthService;

final class AuthController {
    @FXML private StackPane poster;
    @FXML private VBox form, confirmGroup;
    @FXML private Label heading, subtitle, message, hint;
    @FXML private TextField username;
    @FXML private PasswordField password, confirmation;
    @FXML private Button submit;
    private final AppContext context;
    private final Navigator navigator;
    private final Tasks tasks;
    private final boolean registering;
    private final String newOwner;
    private final Timeline timer = new Timeline(new KeyFrame(Duration.millis(250), e -> tick()));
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
        var prefs = context.preferences.current();
        var art = new Landscape(Landscape.Size.POSTER, prefs.theme(), false);
        poster.getChildren().addFirst(art);
        if (prefs.motion() == kg.ecla.shadowvault.model.Preferences.Motion.GLIDE) {
            Platform.runLater(art::shootingStar);
        }
        Appearance.enter(form, prefs.motion(), 0, 16);
        heading.setText(registering ? "Create your vault" : "Welcome back");
        subtitle.setText(registering ? "Set up your private vault on this device." : "Sign in to unlock your local vault.");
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
                }
            }, this::failed);
        }
    }

    private void failed(Exception e) {
        busy(false);
        Forms.error(fields, message, e);
    }

    void close() {
        timer.stop();
        tasks.detachAuthentication();
        if (username != null) username.setText("");
        if (password != null) password.setText("");
        if (confirmation != null) confirmation.setText("");
    }
}
