package kg.ecla.shadowvault.controller;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.LongConsumer;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.UnlockMethod;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.UnlockFactor;
import kg.ecla.shadowvault.service.ValidationException;

import static kg.ecla.shadowvault.model.UnlockMethod.*;

final class UnlockSettingsController implements AutoCloseable {
    @FXML private Button selectFile, selectGoogle, importClient, applyLink, backMethods;
    @FXML private Label methodTitle, methodInfo, linkStatus;
    @FXML private VBox options, credentialsBox;
    @FXML private HBox createPin;
    @FXML private PasswordField linkPassword, linkPin, repeatPin;
    private final AppContext context;
    private final Session session;
    private final Tasks tasks;
    private final BackupController.FilePicker picker;
    private final Runnable finish;
    private final LongConsumer lock;
    private UnlockMethod method = KEY_FILE;
    private Set<UnlockMethod> linked = Set.of();
    private boolean configured;
    private Runnable stop;
    private record State(Set<UnlockMethod> linked, boolean configured) {}

    UnlockSettingsController(AppContext context, Session session, BackupController.FilePicker picker,
                             Runnable finish, LongConsumer lock) {
        this.context = context;
        this.session = session;
        this.picker = picker;
        this.finish = finish;
        this.lock = lock;
        tasks = new Tasks(context, () -> context.auth.isCurrent(session));
    }

    static Path chooseKey(Window parent, boolean create) {
        var chooser = new FileChooser();
        chooser.setTitle(create ? "Save a new key file on a separate drive" : "Choose your key file");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Shadow Vault key (*.svkey)", "*.svkey"));
        if (create) chooser.setInitialFileName("Shadow Vault.svkey");
        var file = create ? chooser.showSaveDialog(parent) : chooser.showOpenDialog(parent);
        return file == null ? null : file.toPath();
    }

    @FXML private void initialize() {
        selectFile.setGraphic(Glyph.KEY.icon());
        selectGoogle.setGraphic(Glyph.GLOBE.icon());
        refresh("");
    }

    private void refresh(String notice) {
        options.setDisable(true);
        applyLink.setDisable(true);
        tasks.run(() -> new State(context.auth.linked(), context.google.configured()), state -> {
            linked = state.linked();
            configured = state.configured();
            render();
            if (!notice.isEmpty()) status(notice, false);
        }, _ -> status("Could not load sign-in settings.", true));
    }

    private static void show(Node n, boolean value) { n.setVisible(value); n.setManaged(value); }

    @FXML private void selectKey() { method = KEY_FILE; render(); }
    @FXML private void selectAccount() { method = GOOGLE; render(); }

    private void render() {
        clear();
        boolean google = method == GOOGLE;
        boolean remove = linked.contains(method);
        boolean needsClient = google && !configured && !remove;
        selectFile.setText(linked.contains(KEY_FILE) ? "Key file  ·  On" : "Key file");
        selectGoogle.setText(linked.contains(GOOGLE) ? "Google  ·  On" : "Google");
        selectFile.getStyleClass().remove("primary");
        selectGoogle.getStyleClass().remove("primary");
        (google ? selectGoogle : selectFile).getStyleClass().add("primary");
        methodTitle.setText((google ? "Google" : "Key file") + " + PIN" + (remove ? "   ·   Enabled" : ""));
        if (remove) methodInfo.setText("Disable this method on this device immediately. "
                + (google ? "The random file stays in Google Drive app data. You can revoke access in your Google account."
                          : "Your key file stays on its drive. Keep it separate from backups."));
        else if (needsClient) methodInfo.setText("A Google Cloud Desktop OAuth client with Drive API enabled is required. "
                + "Choose its JSON from your computer. The client settings stay on this device.");
        else if (google) methodInfo.setText("Continue in your browser. Only a random value goes to private Google Drive app data. "
                + "Your vault and PIN stay local. A signed-in browser may already have access.");
        else methodInfo.setText("Choose a new .svkey file on a separate drive. Disconnect it after use. "
                + "Anyone with your key file, PIN and device profile can unlock your vault.");
        importClient.setText(needsClient ? "Choose Google Desktop client JSON" : "Replace Desktop client JSON");
        show(importClient, google && !remove);
        show(credentialsBox, !needsClient);
        show(createPin, !remove);
        show(applyLink, !needsClient);
        applyLink.setText(remove ? "Disable on this device" : google ? "Connect Google" : "Create key file");
        applyLink.getStyleClass().removeAll("primary", "danger");
        applyLink.getStyleClass().add(remove ? "danger" : "primary");
        options.setDisable(false);
        applyLink.setDisable(false);
        status(remove ? "Changes take effect immediately." : needsClient ? "Key file sign-in works offline."
                : "Use a random PIN. Avoid birthdays and repeated digits.", false);
    }

    @FXML private void importGoogle() {
        var chooser = new FileChooser();
        chooser.setTitle("Google OAuth desktop client");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Desktop client (*.json)", "*.json"));
        java.io.File file;
        try { file = chooser.showOpenDialog(options.getScene().getWindow()); }
        catch (RuntimeException e) { status("Could not open the file picker.", true); return; }
        if (file == null || !context.auth.isCurrent(session)) return;
        options.setDisable(true);
        applyLink.setDisable(true);
        clear();
        tasks.run(() -> {
            context.google.installClient(file.toPath());
            return true;
        }, _ -> refresh("Client ready. Confirm your password and choose a PIN."),
           _ -> { options.setDisable(false); applyLink.setDisable(false); status("Choose a valid Desktop app OAuth JSON file.", true); });
    }

    @FXML private void apply() {
        if (stop != null || !context.auth.isCurrent(session)) return;
        boolean remove = linked.contains(method);
        if (linkPassword.getText().isEmpty()) { status("Enter your master password.", true); return; }
        if (!remove && (!linkPin.getText().matches("[0-9]{8,16}") || !linkPin.getText().equals(repeatPin.getText()))) {
            status("Enter the same 8–16 digit PIN in both fields.", true);
            return;
        }
        UnlockFactor factor = null;
        if (!remove) {
            if (method == GOOGLE) factor = context.google;
            else {
                Path path;
                try { path = picker.choose(options.getScene().getWindow(), true); }
                catch (RuntimeException e) { status("Could not open the file picker.", true); return; }
                if (path == null || !context.auth.isCurrent(session)) return;
                factor = context.keyFile(path);
            }
        }
        var selected = method;
        var chosen = factor;
        char[] master = linkPassword.getText().toCharArray();
        char[] pin = linkPin.getText().toCharArray();
        clear();
        options.setDisable(true);
        applyLink.setDisable(true);
        backMethods.setText("Cancel");
        status(chosen == context.google ? "Confirm access in your browser within two minutes…" : "Checking credentials…", false);
        stop = tasks.sensitive(() -> context.auth.configure(session, master, pin, selected, chosen), until -> {
            stop = null;
            backMethods.setText("Done");
            if (until > 0) { lock.accept(until); return; }
            refresh(remove ? "Disabled on this device." : "Enabled. Lock the vault to try your new sign-in method.");
        }, error -> {
            stop = null;
            backMethods.setText("Done");
            options.setDisable(false);
            applyLink.setDisable(false);
            status(error instanceof ValidationException ? error.getMessage()
                    : remove ? "Could not remove this link. Try again."
                    : selected == GOOGLE ? "Could not link Google. Check authorization, Drive API and your connection."
                    : "Choose a new .svkey file outside the vault folder. Existing files cannot be overwritten.", true);
        }, master, pin);
    }

    private void status(String message, boolean error) {
        linkStatus.getStyleClass().removeAll("muted", "error");
        linkStatus.getStyleClass().add(error ? "error" : "muted");
        linkStatus.setText(message);
    }

    private void clear() { linkPassword.clear(); linkPin.clear(); repeatPin.clear(); }
    @FXML private void back() { finish.run(); }

    @Override public void close() {
        if (stop != null) stop.run();
        tasks.close();
        if (linkPassword != null) clear();
    }
}
