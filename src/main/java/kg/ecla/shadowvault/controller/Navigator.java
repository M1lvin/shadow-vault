package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.net.URI;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.Objects;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import kg.ecla.shadowvault.App;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.AuthService;

public final class Navigator implements AutoCloseable {
    @FunctionalInterface
    interface Browser { void open(URI site) throws IOException; }

    private final Supplier<PasswordClipboard> clipboard;
    private final Browser browser;
    private final BooleanSupplier capsLock;
    private final AppContext context;
    private final Stage stage;
    private final BackupController.FilePicker backupPicker;
    private final BackupController.FilePicker keyPicker;
    private final Scene scene = new Scene(message("Opening your vault…"));
    private Runnable dispose = () -> {};

    public Navigator(AppContext context, Stage stage) {
        this(context, stage, BackupController::chooseFile);
    }

    Navigator(AppContext context, Stage stage, BackupController.FilePicker backupPicker) {
        this(context, stage, backupPicker, PasswordClipboard::system, site -> java.awt.Desktop.getDesktop().browse(site),
                () -> javafx.application.Platform.isKeyLocked(javafx.scene.input.KeyCode.CAPS).orElse(false));
    }

    Navigator(AppContext context, Stage stage, BackupController.FilePicker backupPicker,
              Supplier<PasswordClipboard> clipboard, Browser browser, BooleanSupplier capsLock) {
        this(context, stage, backupPicker, clipboard, browser, capsLock, UnlockSettingsController::chooseKey);
    }

    Navigator(AppContext context, Stage stage, BackupController.FilePicker backupPicker,
              Supplier<PasswordClipboard> clipboard, Browser browser, BooleanSupplier capsLock,
              BackupController.FilePicker keyPicker) {
        this.capsLock = capsLock;
        this.clipboard = clipboard;
        this.browser = browser;
        this.keyPicker = keyPicker;
        this.context = context;
        this.stage = stage;
        this.backupPicker = backupPicker;
    }

    BackupController.FilePicker keyPicker() { return keyPicker; }
    BackupController.FilePicker backupPicker() { return backupPicker; }

    public void start() {
        Appearance.loadFonts();
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setTitle("SHADOW VAULT");
        stage.setMinWidth(Math.min(1024, bounds.getWidth()));
        stage.setMinHeight(Math.min(700, bounds.getHeight()));
        stage.setWidth(Math.min(1280, bounds.getWidth()));
        stage.setHeight(Math.min(800, bounds.getHeight()));
        for (String name : new String[]{"vault", "glass"}) {
            scene.getStylesheets().add(Objects.requireNonNull(App.class.getResource("css/" + name + ".css")).toExternalForm());
        }
        stage.setScene(scene);
        try {
            var mark = (javafx.scene.Group) FXMLLoader.load(App.class.getResource("icons/brand.fxml"));
            var icon = new StackPane(mark);
            icon.getStyleClass().add("app-icon");
            icon.getStylesheets().addAll(scene.getStylesheets());
            icon.resize(48, 48);
            var snapshot = new javafx.scene.SnapshotParameters();
            snapshot.setFill(javafx.scene.paint.Color.TRANSPARENT);
            snapshot.setTransform(javafx.scene.transform.Transform.scale(2, 2));
            stage.getIcons().add(icon.snapshot(snapshot, new javafx.scene.image.WritableImage(96, 96)));
        } catch (IOException e) {
            System.err.println("Window icon unavailable.");
        }
        stage.show();
        var startup = new Tasks(context, () -> true);
        dispose = startup::close;
        startup.run(context::initialize, status -> auth(status, ""), this::fatal);
    }

    void auth(AuthService.Status status, String newOwner) {
        auth(status, newOwner, false);
    }

    private void auth(AuthService.Status status, String newOwner, boolean restored) {
        dispose.run();
        context.auth.logout();
        var form = new AuthController(context, this, status, newOwner, capsLock);
        dispose = form::close;
        if (show("auth", form) && restored) form.success("Backup restored. Sign in as the backup owner.");
    }

    ReadOnlyBooleanProperty focused() { return stage.focusedProperty(); }
    ReadOnlyBooleanProperty minimized() { return stage.iconifiedProperty(); }

    Stage setupWindow(PreferencesController controller) {
        var window = new Stage();
        window.initOwner(stage);
        window.initModality(Modality.WINDOW_MODAL);
        window.setTitle(controller.themeOnly() ? "Shadow Vault  ·  Theme" : "Shadow Vault  ·  Guided setup");
        window.getIcons().setAll(stage.getIcons());
        var bounds = Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight())
                .stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        var content = new Scene(controller.card(), Math.min(controller.themeOnly() ? 746 : 818, bounds.getWidth() - 32),
                Math.min(controller.themeOnly() ? 382 : 656, bounds.getHeight() - 66));
        content.getStylesheets().setAll(scene.getStylesheets());
        window.setScene(content);
        window.setResizable(false);
        window.setOnCloseRequest(event -> {
            event.consume();
            controller.requestClose();
        });
        window.setOnShown(event -> {
            double x = stage.getX() + (stage.getWidth() - window.getWidth()) / 2;
            double y = stage.getY() + (stage.getHeight() - window.getHeight()) / 2;
            window.setX(Math.max(bounds.getMinX(), Math.min(x, bounds.getMaxX() - window.getWidth())));
            window.setY(Math.max(bounds.getMinY(), Math.min(y, bounds.getMaxY() - window.getHeight())));
        });
        return window;
    }

    void unlock(Session session) {
        if (!context.auth.isCurrent(session)) return;
        dispose.run();
        var vault = new VaultController(context, this, session, clipboard.get(), browser);
        dispose = vault::close;
        show("vault", vault);
        if (context.auth.isCurrent(session)) vault.welcome();
    }

    void logout() {
        auth(new AuthService.Status(true, 0), "");
    }

    void restored(AuthService.Status status) {
        context.sidebarPins.clear();
        auth(status, "", true);
    }

    void recoveryRequired(BackupDao.RecoveryRequired error) {
        dispose.run();
        dispose = () -> {};
        var notice = new Label("Restore stopped. Close the app and keep the rollback file for recovery:\n"
                + error.rollbackFile());
        notice.setWrapText(true);
        var panel = new StackPane(notice);
        panel.setStyle("-fx-padding: 32;");
        scene.setRoot(panel);
    }

    private boolean show(String name, Object controller) {
        try {
            Parent root = load(name, controller);
            var preferences = context.preferences.current();
            Appearance.apply(root, preferences);
            scene.setFill(javafx.scene.paint.Color.web(switch (preferences.theme()) {
                case GLASS -> "#101113";
                case AURORA, OBSIDIAN -> "#161B21";
                case MIDNIGHT -> "#0D162A";
                case GRAPHITE -> "#232426";
                case EMERALD -> "#10221F";
                case PEARL -> "#FFFFFF";
                case DUSK -> "#13101C";
                case GLACIER -> "#EFF4FC";
                case SOLSTICE -> "#F8F3ED";
            }));
            scene.setRoot(root);
            Appearance.enter(root, preferences.motion(), 0, name.equals("vault") ? 8 : 0);
            return true;
        } catch (IOException | RuntimeException e) {
            fatal(e);
            return false;
        }
    }

    static Parent load(String name, Object controller) throws IOException {
        var loader = new FXMLLoader(App.class.getResource("fxml/" + name + ".fxml"));
        loader.setController(controller);
        return loader.load();
    }

    private void fatal(Exception e) {
        dispose.run();
        context.auth.logout();
        String text = e instanceof Database.AlreadyOpen ? e.getMessage()
                : "Cannot open the vault. Check the file and folder permissions, then restart.";
        scene.setRoot(message(text));
        System.err.println("Unable to open the vault: " + e.getClass().getSimpleName());
    }

    private static StackPane message(String text) {
        return new StackPane(new Label(text));
    }

    @Override public void close() {
        dispose.run();
        context.close();
    }
}
