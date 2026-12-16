package kg.ecla.shadowvault.controller;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.PixelFormat;
import javafx.stage.Stage;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Item;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

// Run explicitly on a graphical desktop with -Dtest=FxScenarioIT test.
class FxScenarioIT {
    @TempDir Path temp;
    private Stage stage;
    private AppContext context;
    private Navigator navigator;

    @BeforeAll static void startToolkit() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            ready.countDown();
        });
        assertTrue(ready.await(15, TimeUnit.SECONDS));
    }

    @AfterAll static void stopToolkit() { Platform.exit(); }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }

    private void open() throws Exception {
        context = new AppContext(temp.resolve("vault/vault.db"), Clock.systemDefaultZone());
        fx(() -> {
            stage = new Stage();
            navigator = new Navigator(context, stage);
            navigator.start();
            return null;
        });
        until("authentication", () -> node("submit") != null);
        String expectedScale = System.getProperty("test.expectedScale");
        if (expectedScale != null) {
            assertEquals(Double.parseDouble(expectedScale), fx(stage::getOutputScaleX), 0.01);
        }
    }

    @AfterEach void close() throws Exception {
        if (navigator == null) return;
        fx(() -> {
            navigator.close();
            navigator = null;
            stage.close();
            return null;
        });
        assertTrue(context.awaitClosed(10));
    }

    private Node node(String id) { return stage.getScene().lookup("#" + id); }
    private String label(String id) { return ((Label) node(id)).getText(); }

    @SuppressWarnings("unchecked")
    private TableView<Item> table() { return (TableView<Item>) node("table"); }

    private void until(String state, BooleanSupplier condition) throws Exception {
        // Count completed FX polls so a suspended desktop does not consume the entire wait.
        for (int poll = 0; poll < 600; poll++) {
            if (fx(condition::getAsBoolean)) return;
            TimeUnit.MILLISECONDS.sleep(50);
        }
        snapshot("failure");
        fail("Timed out waiting for " + state);
    }

    private void type(String field, String value) throws Exception {
        fx(() -> {
            ((TextInputControl) node(field)).setText(value);
            return null;
        });
    }

    private void press(String action) throws Exception {
        fx(() -> {
            Button button = (Button) node(action);
            assertNotNull(button, action);
            assertFalse(button.isDisabled(), action);
            button.fire();
            return null;
        });
    }

    private void snapshot(String name) throws Exception {
        // Wait for the scene transition and at least one layout pulse in this test thread.
        TimeUnit.MILLISECONDS.sleep(300);
        BufferedImage image = fx(() -> {
            var frame = stage.getScene().snapshot(null);
            int w = (int) frame.getWidth(), h = (int) frame.getHeight();
            int[] pixels = new int[w * h];
            frame.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
            var result = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            result.setRGB(0, 0, w, h, pixels, 0, w);
            return result;
        });
        Path folder = Files.createDirectories(Path.of("target", "fx"));
        ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
    }

    private void signIn() throws Exception {
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("vault", () -> node("add") != null && !node("add").isDisabled());
    }

    @SuppressWarnings("unchecked")
    private void category(String control, Category value) throws Exception {
        fx(() -> {
            ((ComboBox<Category>) node(control)).setValue(value);
            return null;
        });
    }

    @Test void actualScreensAndReopen() throws Exception {
        open();
        snapshot("register");
        assertTrue(Files.isRegularFile(temp.resolve("vault/vault.db")));
        type("username", "Demo");
        type("password", "short");
        type("confirmation", "short");
        press("submit");
        until("registration validation", () -> label("message").contains("at least 8"));
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("sign in", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        snapshot("login");
        type("password", "incorrect");
        press("submit");
        until("wrong password", () -> label("message").equals("Invalid username or password"));
        signIn();
        until("empty vault", () -> node("emptyAction") != null);
        snapshot("empty");
        press("emptyAction");
        type("title", "Design archive");
        type("website", "javascript:bad");
        type("login", "demo@example.test");
        type("password", "fixture value");
        type("note", "Sample for the local demonstration.");
        category("category", new Category(2, "Work"));
        press("save");
        assertTrue(fx(() -> label("message").contains("https")));
        snapshot("editor");
        type("website", "https://archive.example");
        press("save");
        until("details", () -> node("reveal") != null);
        assertEquals(1, fx(() -> table().getItems().size()));
        assertEquals("Work", fx(() -> table().getItems().getFirst().category().name()));
        assertFalse(fx(() -> label("password").contains("fixture")));
        snapshot("vault");
        press("reveal");
        assertTrue(fx(() -> label("password").startsWith("fixture")));
        press("edit");
        type("title", "Creative archive");
        press("save");
        until("edited", () -> node("reveal") != null && label("title").startsWith("Creative"));
        type("search", "absent");
        until("no results", () -> table().getItems().isEmpty());
        snapshot("no-results");
        type("search", "archive.example");
        until("website result", () -> node("reveal") != null);
        category("filter", Category.NONE);
        until("category filter", () -> table().getItems().isEmpty());
        press("all");
        until("reset", () -> node("reveal") != null);
        press("delete");
        snapshot("confirm");
        fx(() -> {
            ((Button) node("overlay").lookupAll(".button").stream()
                    .filter(n -> n instanceof Button b && b.isCancelButton()).findFirst().orElseThrow()).fire();
            return null;
        });
        until("cancel", () -> node("reveal") != null);
        close();
        open();
        signIn();
        until("reopened", () -> node("reveal") != null);
        assertTrue(fx(() -> label("title").startsWith("Creative")));
        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            return null;
        });
        until("compact", () -> node("view").isVisible());
        snapshot("compact");
        press("view");
        until("compact details", () -> node("reveal") != null);
        snapshot("compact-details");
        press("delete");
        press("confirmDelete");
        until("removed", () -> label("counter").equals("0 items"));
        press("add");
        snapshot("compact-form");
        assertTrue(fx(() -> {
            var save = node("save");
            return save.localToScene(save.getBoundsInLocal()).getMaxY() <= stage.getScene().getHeight();
        }), "Save must remain within the visible scene");
        press("cancel");
        press("logout");
        until("logout", () -> node("submit") != null);
        assertTrue(fx(() -> node("table") == null));
        for (int i = 0; i < 5; i++) {
            type("username", "Demo");
            type("password", "incorrect");
            press("submit");
            until("attempt", () -> !label("message").isEmpty());
        }
        assertTrue(fx(() -> node("submit").isDisabled() && label("message").contains("Try again")));
        snapshot("locked");
    }

    @Test void callbackFromPreviousSessionIsDiscarded() throws Exception {
        context = new AppContext(temp.resolve("other.db"), Clock.systemUTC());
        context.initialize();
        context.auth.register("Demo", "test data".toCharArray(), "test data".toCharArray());
        var session = context.auth.login("Demo", "test data".toCharArray()).session();
        var published = new AtomicBoolean();
        var tasks = new Tasks(context, () -> context.auth.isCurrent(session));
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            fx(() -> tasks.run(() -> {
                running.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new TimeoutException();
                return "old data";
            }, value -> published.set(true), error -> published.set(true)));
            assertTrue(running.await(10, TimeUnit.SECONDS));
            context.auth.logout();
            release.countDown();
            context.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertFalse(fx(published::get));
            assertFalse(context.auth.isCurrent(session));
        } finally {
            release.countDown();
            context.close();
            assertTrue(context.awaitClosed(10));
        }
    }
}
