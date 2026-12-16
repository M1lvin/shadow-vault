package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.util.Objects;
import javafx.animation.FadeTransition;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;
import kg.ecla.shadowvault.App;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.AuthService;

public final class Navigator implements AutoCloseable {
    private final AppContext context;
    private final Stage stage;
    private final Scene scene = new Scene(message("Opening your vault…"));
    private Runnable dispose = () -> {};

    public Navigator(AppContext context, Stage stage) {
        this.context = context;
        this.stage = stage;
    }

    public void start() {
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setTitle("SHADOW VAULT");
        stage.setMinWidth(Math.min(1024, bounds.getWidth()));
        stage.setMinHeight(Math.min(700, bounds.getHeight()));
        stage.setWidth(Math.min(1280, bounds.getWidth()));
        stage.setHeight(Math.min(800, bounds.getHeight()));
        scene.getStylesheets().add(Objects.requireNonNull(App.class.getResource("css/vault.css")).toExternalForm());
        stage.setScene(scene);
        stage.show();
        var startup = new Tasks(context, () -> true);
        dispose = startup::close;
        startup.run(context::initialize, status -> auth(status, ""), this::fatal);
    }

    void auth(AuthService.Status status, String newOwner) {
        dispose.run();
        context.auth.logout();
        var form = new AuthController(context, this, status, newOwner);
        dispose = form::close;
        show("auth", form);
    }

    void unlock(Session session) {
        if (!context.auth.isCurrent(session)) return;
        dispose.run();
        var vault = new VaultController(context, this, session);
        dispose = vault::close;
        show("vault", vault);
    }

    void logout() {
        auth(new AuthService.Status(true, 0), "");
    }

    private void show(String name, Object controller) {
        try {
            Parent root = load(name, controller);
            scene.setRoot(root);
            var fade = new FadeTransition(Duration.millis(150), root);
            fade.setFromValue(0.65);
            fade.setToValue(1);
            fade.play();
        } catch (IOException | RuntimeException e) {
            fatal(e);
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
