package kg.ecla.shadowvault.controller;

import java.util.Arrays;
import java.util.Map;
import java.util.function.BooleanSupplier;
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
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.model.Preferences.Motion;
import kg.ecla.shadowvault.model.Preferences.Theme;
import kg.ecla.shadowvault.service.AuthService;
import kg.ecla.shadowvault.model.UnlockMethod;
import kg.ecla.shadowvault.service.UnlockFactor;
import kg.ecla.shadowvault.service.ValidationException;

final class AuthController {
    @FXML private StackPane background, poster, lockMark;
    @FXML private VBox form, confirmGroup, restorePreview;
    @FXML private Label heading, subtitle, message, hint, restoreName, restoreInfo;
    @FXML private Label usernameMark, passwordMark, confirmationMark, capsWarning;
    @FXML private TextField username;
    @FXML private PasswordField password, confirmation;
    @FXML private Button submit, showPassword, restoreBackup;
    @FXML private VBox usernameRow, passwordRow, pinRow;
    @FXML private PasswordField unlockPin;
    @FXML private Label pinLabel;
    @FXML private HBox otherMethods;
    @FXML private Button byKey, byGoogle, signInHelp;
    private java.util.Set<UnlockMethod> linked = java.util.Set.of();
    private UnlockMethod alternate;
    private Runnable stopUnlock;
    private MasterPassword master;
    private BackupDao.Preview selected;
    private final BooleanSupplier capsLock;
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

    AuthController(AppContext context, Navigator navigator, AuthService.Status status, String newOwner,
                   BooleanSupplier capsLock) {
        this.capsLock = capsLock;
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
        Forms.clearOnEdit(fields, message);
        message.managedProperty().bind(message.textProperty().isNotEmpty());
        master = new MasterPassword(password, showPassword, navigator.focused());
        capsWarning.setGraphic(Glyph.ALERT.icon());
        submit.setContentDisplay(ContentDisplay.RIGHT);
        hint.setGraphic(Glyph.SHIELD.icon());
        password.focusedProperty().addListener((_, _, _) -> updateCapsWarning());
        confirmation.focusedProperty().addListener((_, _, focused) -> {
            if (focused) master.mask();
            updateCapsWarning();
        });
        username.focusedProperty().addListener((_, _, focused) -> {
            if (focused) master.mask();
        });
        form.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.CAPS) updateCapsWarning();
        });
        var prefs = context.preferences.current();
        var art = new Landscape(Landscape.Size.POSTER, prefs.theme(), false);
        if (prefs.theme() == Theme.GLASS) {
            poster.setManaged(false);
            poster.setVisible(false);
            if (prefs.landscape()) background.getChildren().addFirst(art);
        } else {
            poster.getChildren().addFirst(art);
        }
        art.live(prefs);
        Appearance.enter(form, prefs.motion(), 0, 8);
        confirmGroup.setManaged(registering);
        confirmGroup.setVisible(registering);
        restoreBackup.setManaged(!registering);
        restoreBackup.setVisible(!registering);
        password.setPromptText(registering ? "At least 8 characters" : "Enter your master password");
        hint.setText(registering ? "Keep your master password safe. It cannot be recovered." : "Local vault");
        preview(null);
        byKey.setGraphic(Glyph.KEY.icon());
        byGoogle.setGraphic(Glyph.GLOBE.icon());
        signInHelp.setGraphic(Glyph.SHIELD.icon());
        if (!registering && context.auth.allowsDeviceLinks()) tasks.run(context.auth::linked, methods -> {
            linked = methods;
            updateMethods();
        }, _ -> updateMethods());
        username.setText(newOwner);
        if (!newOwner.isEmpty()) success("Account created. Sign in to continue.");
        timer.setCycleCount(Timeline.INDEFINITE);
        if (lockedUntil > 0) {
            tick();
            if (lockedUntil > 0) timer.play();
        }
        Platform.runLater(() -> (newOwner.isEmpty() ? username : password).requestFocus());
    }

    void success(String text) {
        if (lockedUntil > 0) return;
        message.getStyleClass().add("success");
        message.setText(text);
    }

    private static void show(javafx.scene.Node node, boolean value) { node.setManaged(value); node.setVisible(value); }

    private void updateMethods() {
        boolean available = context.auth.allowsDeviceLinks() && !registering && selected == null && alternate == null;
        show(otherMethods, available && !linked.isEmpty());
        show(byKey, linked.contains(UnlockMethod.KEY_FILE));
        show(byGoogle, linked.contains(UnlockMethod.GOOGLE));
        show(signInHelp, available && linked.isEmpty());
        show(hint, !signInHelp.isVisible());
        signInHelp.setDisable(busy || lockedUntil > 0);
    }

    @FXML private void help() {
        resetMessage();
        success("Unlock first, then add Google or a key file in Settings → Privacy → Sign-in methods.");
    }

    @FXML private void byFile() { switchMethod(UnlockMethod.KEY_FILE); }
    @FXML private void byGoogle() { switchMethod(UnlockMethod.GOOGLE); }

    private void switchMethod(UnlockMethod method) {
        master.mask();
        password.clear();
        unlockPin.clear();
        resetMessage();
        alternate = method;
        show(usernameRow, method == null);
        show(passwordRow, method == null);
        show(pinRow, method != null);
        if (method == null) {
            hint.setText("Local vault");
            preview(null);
            username.requestFocus();
            return;
        }
        boolean google = method == UnlockMethod.GOOGLE;
        pinLabel.setText(google ? "Google sign-in PIN" : "Key file PIN");
        subtitle.setText(google ? "Enter your PIN, then choose your Google account."
                : "Enter your PIN, then choose your .svkey file.");
        hint.setText(google ? "PIN stays local" : "Offline sign-in");
        restoreBackup.setGraphic(Glyph.BACK.icon());
        restoreBackup.setCancelButton(true);
        busy(false);
        unlockPin.requestFocus();
    }

    private void alternateLogin() {
        if (!unlockPin.getText().matches("[0-9]{8,16}")) {
            message.setText("Enter your 8–16 digit PIN.");
            return;
        }
        UnlockFactor factor;
        if (alternate == UnlockMethod.GOOGLE) factor = context.google;
        else {
            java.nio.file.Path file;
            try { file = navigator.keyPicker().choose(form.getScene().getWindow(), false); }
            catch (RuntimeException e) { unlockPin.clear(); message.setText("Could not open the file picker."); return; }
            if (file == null) { unlockPin.clear(); return; }
            factor = context.keyFile(file);
        }
        char[] pin = unlockPin.getText().toCharArray();
        unlockPin.clear();
        busy(true);
        if (alternate == UnlockMethod.GOOGLE) success("Confirm in your browser within two minutes.");
        stopUnlock = tasks.sensitive(() -> context.auth.unlock(factor, pin), result -> {
            stopUnlock = null;
            resetMessage();
            if (result.session() != null) navigator.unlock(result.session());
            else rejected(result.lockedUntil());
        }, _ -> {
            stopUnlock = null;
            busy(false);
            resetMessage();
            message.setText(alternate == UnlockMethod.GOOGLE
                    ? "Google sign-in failed. Check the linked account or use your password."
                    : "Could not use this key file. Try again or use your password.");
        }, pin);
    }

    private void updateCapsWarning() {
        capsWarning.setVisible((password.isFocused() || confirmation.isFocused())
                && capsLock.getAsBoolean());
    }

    private void tick() {
        long remaining = lockedUntil - context.clock.millis();
        if (remaining <= 0) {
            timer.stop();
            lockedUntil = 0;
            message.setText("");
            busy(false);
            (alternate == null ? password : unlockPin).requestFocus();
        } else {
            form.setDisable(true);
            signInHelp.setDisable(true);
            restoreBackup.setDisable(selected == null);
            message.setText("Too many attempts. Try again in " + ((remaining + 999) / 1000) + " s.");
        }
    }

    private void busy(boolean value) {
        busy = value;
        form.setDisable(value || lockedUntil > 0);
        updateMethods();
        if (alternate != null) {
            restoreBackup.setDisable(lockedUntil > 0);
            restoreBackup.setText(value ? "Cancel" : "Use password");
            submit.setText(value ? "Unlocking…" : alternate == UnlockMethod.GOOGLE
                    ? "Continue with Google" : "Choose key file");
            return;
        }
        restoreBackup.setDisable(value || (lockedUntil > 0 && selected == null));
        if (selected != null) submit.setText(value ? "Restoring…" : "Replace current vault");
        else if (registering) submit.setText(value ? "Creating vault…" : "Create account");
        else submit.setText(value ? "Unlocking…" : "Unlock vault");
    }

    @FXML private void submit() {
        if (busy || lockedUntil > 0) return;
        resetMessage();
        if (alternate != null) { alternateLogin(); return; }
        String name = username.getText();
        master.mask();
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
            var source = selected;
            if (source == null) {
                tasks.run(() -> context.auth.login(name, secret), result -> {
                    if (result.session() != null) navigator.unlock(result.session());
                    else rejected(result.lockedUntil());
                }, this::failed);
            } else {
                tasks.run(() -> context.backup.restoreAtSignIn(source, name, secret), result -> {
                    if (result.restored() != null) navigator.restored(result.restored());
                    else rejected(result.lockedUntil());
                }, this::restoreFailed);
            }
        }
    }

    @FXML private void togglePassword() {
        master.toggle(context.preferences.current().revealSeconds());
    }

    @FXML private void restore() {
        if (alternate != null) {
            if (stopUnlock != null) {
                stopUnlock.run();
                stopUnlock = null;
                context.auth.logout();
            }
            switchMethod(null);
            return;
        }
        if (busy) return;
        master.mask();
        if (selected != null) {
            password.setText("");
            preview(null);
            if (lockedUntil > 0) tick();
            else username.requestFocus();
            return;
        }
        if (lockedUntil > 0) return;
        resetMessage();
        java.nio.file.Path file;
        try {
            file = navigator.backupPicker().choose(restoreBackup.getScene().getWindow(), false);
        } catch (RuntimeException e) {
            message.setText("Could not open the file picker.");
            return;
        }
        if (file == null) return;
        password.setText("");
        busy(true);
        submit.setText("Checking backup…");
        tasks.run(() -> context.backup.inspectAtSignIn(file), source -> {
            preview(source);
            restoreBackup.requestFocus();
        }, _ -> {
            busy(false);
            message.setText("Cannot read a valid vault backup. Choose another file.");
        });
    }

    private void preview(BackupDao.Preview source) {
        selected = source;
        boolean replacing = source != null;
        resetMessage();
        restorePreview.setVisible(replacing);
        restorePreview.setManaged(replacing);
        restoreName.setText(replacing ? source.file().getFileName().toString() : "");
        restoreInfo.setText(replacing ? BackupController.describe(source) : "");
        restoreBackup.setText(replacing ? "Cancel" : "Restore backup");
        restoreBackup.setGraphic((replacing ? Glyph.BACK : Glyph.RESET).icon());
        restoreBackup.setCancelButton(replacing);
        submit.setDefaultButton(!replacing);
        submit.getStyleClass().removeAll("primary", "danger");
        submit.getStyleClass().add(replacing ? "danger" : "primary");
        submit.setGraphic((replacing ? Glyph.RESET : Glyph.NEXT).icon());
        boolean glass = context.preferences.current().theme() == Theme.GLASS;
        lockMark.getChildren().setAll(glass ? GlassArt.dial()
                : (replacing ? Glyph.RESET : registering ? Glyph.SHIELD : Glyph.LOCK).icon());
        if (replacing) {
            heading.setText("Restore backup");
            subtitle.setText("Confirm with your current username and master password. You’ll sign in again after restoring.");
        } else if (registering) {
            heading.setText("Create your vault");
            subtitle.setText(glass ? "Set up Shadow Vault, your offline password manager." : "Set up your private vault on this device.");
        } else {
            heading.setText(glass ? "Shadow Vault" : "Welcome back");
            subtitle.setText(glass ? "Unlock your offline password manager." : "Sign in to unlock your vault.");
        }
        busy(false);
    }

    private void resetMessage() {
        message.getStyleClass().remove("success");
        Forms.reset(fields, message);
    }

    private void restoreFailed(Exception error) {
        if (error instanceof BackupDao.RecoveryRequired recovery) navigator.recoveryRequired(recovery);
        else if (error instanceof ValidationException) failed(error);
        else {
            preview(null);
            message.setText("Restore failed. Your previous vault is still in use. Check the backup and available space.");
        }
    }

    private void rejected(long deadline) {
        lockedUntil = deadline;
        busy(false);
        if (lockedUntil > 0) {
            tick();
            if (lockedUntil > 0) timer.play();
            return;
        }
        if (alternate != null) {
            message.setText("Invalid PIN or sign-in method.");
            unlockPin.requestFocus();
            return;
        }
        message.setText("Invalid username or password");
        password.requestFocus();
        if (context.preferences.current().motion() == Motion.GLIDE) {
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

    private void failed(Exception e) {
        busy(false);
        Forms.error(fields, message, e);
    }

    void close() {
        if (shake != null) shake.stop();
        timer.stop();
        if (stopUnlock != null) stopUnlock.run();
        if (unlockPin != null) unlockPin.clear();
        tasks.detachAuthentication();
        if (username != null) username.setText("");
        if (master != null) master.close();
        selected = null;
        if (confirmation != null) confirmation.setText("");
    }
}
