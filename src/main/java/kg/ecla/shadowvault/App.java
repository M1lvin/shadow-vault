package kg.ecla.shadowvault;

import java.nio.file.Path;
import java.time.Clock;
import javafx.application.Application;
import javafx.stage.Stage;
import kg.ecla.shadowvault.controller.Navigator;

public final class App extends Application {
    private Navigator navigator;

    @Override public void start(Stage stage) {
        var path = Path.of(System.getProperty("user.home"), ".shadowvault", "vault.db");
        navigator = new Navigator(new AppContext(path, Clock.systemDefaultZone()), stage);
        navigator.start();
    }

    @Override public void stop() {
        if (navigator != null) navigator.close();
    }

    public static void main(String[] args) { launch(args); }
}
