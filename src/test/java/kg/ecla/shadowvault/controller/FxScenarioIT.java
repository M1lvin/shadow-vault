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
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseDragEvent;
import javafx.stage.Stage;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.AccountMap.Kind;
import kg.ecla.shadowvault.model.AccountMap.Link;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.DashboardLayout;
import kg.ecla.shadowvault.model.DashboardDraft.Preset;
import kg.ecla.shadowvault.model.DashboardLayout.Block;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.model.Item;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.*;
import kg.ecla.shadowvault.service.PreferenceStore;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

// Run explicitly on a graphical desktop with -Dtest=FxScenarioIT test.
class FxScenarioIT {
    @TempDir Path temp;
    private Stage stage;
    private final AtomicBoolean capsLock = new AtomicBoolean();
    private AppContext context;
    private Navigator navigator;
    private DemoClipboard demoClipboard;
    private final java.util.concurrent.atomic.AtomicReference<java.net.URI> openedSite =
            new java.util.concurrent.atomic.AtomicReference<>();

    private static final class DemoClipboard implements PasswordClipboard.Port {
        private String value, marker;
        private int copies;
        @Override public boolean put(String text, String token) {
            value = text;
            marker = token;
            copies++;
            return true;
        }
        @Override public boolean owns(String text, String token) {
            return text.equals(value) && token.equals(marker);
        }
        @Override public void clear() { value = marker = null; }
    }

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
        open(BackupController::chooseFile);
    }

    private void open(BackupController.FilePicker picker) throws Exception {
        open(picker, false);
    }

    private void open(BackupController.FilePicker picker, boolean testTour) throws Exception {
        open(picker, testTour, false);
    }

    private void open(BackupController.FilePicker picker, boolean testTour, boolean testSetup) throws Exception {
        Path vaultDirectory = Files.createDirectories(temp.resolve("vault"));
        var preferences = vaultDirectory.resolve(".preferences-v1");
        if (!testSetup && !Files.exists(preferences)) new PreferenceStore(preferences).save(Preferences.DEFAULT);
        if (!testTour) Files.writeString(vaultDirectory.resolve(".tour-v1-complete"), "");
        context = new AppContext(vaultDirectory.resolve("vault.db"), Clock.systemDefaultZone());
        fx(() -> {
            stage = new Stage();
            navigator = new Navigator(context, stage, picker,
                    () -> demoClipboard == null ? PasswordClipboard.system() : PasswordClipboard.timed(demoClipboard),
                    openedSite::set, capsLock::get, (_, _) -> temp.resolve("demo.svkey"));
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

    private Stage activeWindow() {
        return javafx.stage.Window.getWindows().stream()
                .filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(window -> window.getOwner() == stage && window.isShowing())
                .findFirst().orElse(stage);
    }

    private Node node(String id) {
        var scene = activeWindow().getScene();
        var match = scene.lookup("#" + id);
        if (match != null) return match;
        // ScrollPane attaches its content through its skin during the first CSS pass.
        // The test can send the next event before that pulse on a fast desktop.
        scene.getRoot().applyCss();
        return scene.lookup("#" + id);
    }
    private String label(String id) { return ((Label) node(id)).getText(); }

    @SuppressWarnings("unchecked")
    private TableView<Item> table() { return (TableView<Item>) node("table"); }

    private void until(String state, BooleanSupplier condition) throws Exception {
        // Count completed FX polls so a suspended desktop does not consume the entire wait.
        for (int poll = 0; poll < 600; poll++) {
            if (fx(condition::getAsBoolean)) return;
            TimeUnit.MILLISECONDS.sleep(50);
        }
        // Never capture a generated secret or a revealed password in a diagnostic image.
        if (fx(() -> node("generated") == null && node("password") == null)) snapshot("failure");
        fail("Timed out waiting for " + state);
    }

    private void type(String field, String value) throws Exception {
        fx(() -> {
            ((TextInputControl) node(field)).setText(value);
            return null;
        });
    }

    private void key(String field, KeyCode code) throws Exception {
        key(field, code, false);
    }

    private void key(String field, KeyCode code, boolean controlDown) throws Exception {
        fx(() -> {
            activeWindow().getScene().getRoot().applyCss();
            Node target = node(field);
            target.requestFocus();
            target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, controlDown, false, false));
            return null;
        });
    }

    private void deleteItem() throws Exception {
        fx(() -> {
            var menu = (MenuButton) node("itemMore");
            assertEquals("Delete…", menu.getItems().getFirst().getText());
            menu.getItems().getFirst().fire();
            return null;
        });
    }

    private void editDashboard() throws Exception {
        key("dashboard", KeyCode.K, true);
        type("actionSearch", "Customize dashboard");
        key("actionSearch", KeyCode.ENTER);
        until("dashboard editor", () -> node("layoutEditor") != null);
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
        TimeUnit.MILLISECONDS.sleep(350);
        for (int pulse = 0; pulse < 30 && fx(() -> activeWindow().getScene().getRoot().getOpacity() < 1); pulse++)
            TimeUnit.MILLISECONDS.sleep(50);
        BufferedImage image = fx(() -> {
            var frame = activeWindow().getScene().snapshot(null);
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

    private void prepareSignIn() throws Exception {
        var directory = Files.createDirectories(temp.resolve("vault"));
        var demo = new AppContext(directory.resolve("vault.db"), Clock.systemDefaultZone());
        try (demo) {
            demo.initialize();
            demo.auth.register("Demo", "temporary test phrase".toCharArray(), "temporary test phrase".toCharArray());
            demo.preferences.save(Preferences.DEFAULT);
        }
        assertTrue(demo.awaitClosed(10));
    }

    @Test void shadowMapLinksAndSimulatesLoss() throws Exception {
        prepareSignIn();
        var demo = new AppContext(temp.resolve("vault/vault.db"), Clock.systemUTC());
        var ids = new java.util.ArrayList<java.util.UUID>();
        try (demo) {
            demo.initialize();
            var session = demo.auth.login("Demo", "temporary test phrase".toCharArray()).session();
            var category = demo.vault.categories(session).stream().map(g -> g.category())
                    .filter(c -> c.name().equals("Personal")).findFirst().orElse(Category.NONE);
            for (String name : new String[]{"Primary mail", "Studio", "GitHub", "Cloud drive", "Travel", "Music", "Wallet"}) {
                var password = name.equals("Studio") || name.equals("Travel") ? "sample" : java.util.UUID.randomUUID().toString();
                ids.add(demo.vault.create(session, new LoginData(name, "", category, "demo", password, "")));
            }
            demo.vault.addLink(session, new Link(ids.get(0), ids.get(1), Kind.SIGN_IN));
            demo.vault.addLink(session, new Link(ids.get(1), ids.get(2), Kind.RECOVERY));
            demo.vault.addLink(session, new Link(ids.get(0), ids.get(3), Kind.SIGN_IN));
            demo.vault.addLink(session, new Link(ids.get(3), ids.get(4), Kind.SIGN_IN));
            demo.vault.addLink(session, new Link(ids.get(0), ids.get(5), Kind.RECOVERY));
        }
        assertTrue(demo.awaitClosed(10));
        open();
        signIn();
        press("shadowMap");
        until("account map", () -> node("mapCount") != null && label("mapCount").equals("7 accounts  ·  5 links"));
        assertEquals("Primary mail", fx(() -> label("mapTitle")));
        TimeUnit.MILLISECONDS.sleep(230);
        snapshot("map");
        press("mapLoss");
        assertTrue(fx(() -> node("mapLinks").lookupAll(".label").stream()
                .anyMatch(n -> "5 accounts at risk".equals(((Label) n).getText()))));
        TimeUnit.MILLISECONDS.sleep(850);
        snapshot("map-loss");
        key("mapSurface", KeyCode.ESCAPE);
        assertFalse(fx(() -> node("mapMode").isVisible()));
        press("mapNewLink");
        choose("mapAccount", ids.getFirst());
        assertTrue(fx(() -> node("linkSave").isDisabled()));
        choose("mapAccount", ids.get(1));
        assertTrue(fx(() -> node("linkSave").isDisabled()));
        choose("mapKind", Kind.RECOVERY);
        choose("mapAccount", ids.get(6));
        snapshot("map-link");
        press("linkSave");
        until("new recovery link", () -> label("mapCount").endsWith("6 links") && !node("mapNewLink").isDisabled());
        type("mapSearch", "wallet");
        assertEquals("Wallet", fx(() -> label("mapTitle")));
        press("mapOpen");
        until("login details", () -> node("title") instanceof Label title && title.getText().equals("Wallet"));
        press("close");
        fx(() -> { ((Button) node("mapLinks").lookup(".map-unlink")).fire(); return null; });
        press("linkSave");
        until("removed link", () -> label("mapCount").endsWith("5 links") && !node("mapNewLink").isDisabled());
        String before = fx(() -> label("mapZoom"));
        press("mapZoomIn");
        until("zoom", () -> !label("mapZoom").equals(before));
        press("mapFit");
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        snapshot("map-compact");
        key("mapSurface", KeyCode.L, true);
        until("lock closes map", () -> node("submit") != null && node("mapSurface") == null);
    }

    @Test void shadowMapDemoFocusAndExpansionAreReadOnly() throws Exception {
        prepareSignIn();
        open();
        signIn();
        press("shadowMap");
        until("empty map", () -> node("mapBlank") != null && node("mapBlank").isVisible());
        press("mapDemo");
        assertEquals("Demo  ·  7 accounts  ·  6 links", fx(() -> label("mapCount")));
        assertTrue(fx(() -> !node("mapOpen").isVisible() && node("mapNewLink").isDisabled()
                && node("mapNewLogin").isDisabled()));
        assertEquals("1", fx(() -> label("mapFirstValue")));
        assertEquals("3", fx(() -> label("mapSecondValue")));
        press("mapFocus");
        TimeUnit.MILLISECONDS.sleep(240);
        snapshot("map-focus");
        key("mapSurface", KeyCode.E);
        assertFalse(fx(() -> node("mapPanel").isVisible()));
        key("mapSurface", KeyCode.ESCAPE);
        assertTrue(fx(() -> node("mapPanel").isVisible()));
        press("mapLoss");
        assertEquals("3", fx(() -> label("mapFirstValue")));
        assertEquals("2", fx(() -> label("mapSecondValue")));
        assertTrue(fx(() -> node("mapFocus").isDisabled()));
        key("mapSurface", KeyCode.ESCAPE);
        key("mapSurface", KeyCode.F);
        type("mapSearch", "Studio");
        assertEquals("Studio", fx(() -> label("mapTitle")));
        assertEquals("1", fx(() -> label("mapFirstValue")));
        assertEquals("1", fx(() -> label("mapSecondValue")));
        key("mapSurface", KeyCode.ENTER);
        key("mapSurface", KeyCode.N, true);
        assertNull(fx(() -> node("editor")));
        assertNull(fx(() -> node("detailsHeading")));
        press("mapDemo");
        assertTrue(fx(() -> node("mapBlank").isVisible()));
        assertEquals("0 accounts  ·  0 links", fx(() -> label("mapCount")));
        press("shadowMap");
        until("empty after reload", () -> !node("mapDemo").isDisabled() && node("mapBlank").isVisible());
        assertEquals("0 accounts  ·  0 links", fx(() -> label("mapCount")));
    }

    @Test void shadowMapStartsEmptyAndOpensEditor() throws Exception {
        prepareSignIn();
        open();
        signIn();
        key("add", KeyCode.M, true);
        until("empty map", () -> node("mapBlank") != null && node("mapBlank").isVisible());
        assertTrue(fx(() -> node("mapNewLink").isDisabled()));
        snapshot("map-empty");
        for (int i = 0; i < 2; i++) {
            press(i == 0 ? "firstMapLogin" : "mapNewLogin");
            until("login editor", () -> node("title") instanceof TextField);
            type("title", "Example mail");
            type("login", "demo");
            type("password", java.util.UUID.randomUUID().toString());
            press("save");
            String count = i == 0 ? "1 account" : "2 accounts";
            until("saved map login", () -> label("mapCount").startsWith(count) && !node("mapNewLogin").isDisabled());
        }
        String first = fx(() -> label("mapTitle"));
        key("mapSurface", KeyCode.RIGHT);
        assertNotEquals(first, fx(() -> label("mapTitle")));
        press("mapNewLink");
        assertTrue(fx(() -> node("linkVersion").isVisible()));
        fx(() -> {
            var provider = ((ComboBox<?>) node("mapProvider")).getValue();
            var choice = (ComboBox<?>) node("mapAccount");
            choice.getSelectionModel().select(choice.getItems().indexOf(provider) == 0 ? 1 : 0);
            return null;
        });
        press("linkCancel");
        assertEquals("2 accounts  ·  0 links", fx(() -> label("mapCount")));
        key("mapSurface", KeyCode.ESCAPE);
        until("leaving map", () -> node("mapSurface") == null && table().getItems().size() == 2);
    }

    private boolean renderedPassword(boolean visible) {
        var field = (PasswordField) node("password");
        String expected = visible ? field.getText() : "\u25cf".repeat(field.getLength());
        return !expected.isEmpty() && field.lookupAll(".text").stream()
                .anyMatch(n -> n instanceof javafx.scene.text.Text text && expected.equals(text.getText()));
    }

    private void checkUnlockLayout(String screenshot) throws Exception {
        snapshot(screenshot);
        fx(() -> {
            for (String id : java.util.List.of("heading", "subtitle", "showPassword", "submit", "restoreBackup")) {
                var control = (Labeled) node(id);
                var bounds = control.localToScene(control.getBoundsInLocal());
                assertTrue(bounds.getMinY() >= 0 && bounds.getMaxY() <= stage.getScene().getHeight(), id);
                assertTrue(bounds.getMaxX() <= stage.getScene().getWidth(), id);
                assertFalse(control.isTextTruncated(), id);
            }
            return null;
        });
    }

    private void checkUnlockMotion(int expectedMillis) throws Exception {
        var duration = new CompletableFuture<Double>();
        fx(() -> {
            stage.getScene().rootProperty().addListener((_, _, next) -> Platform.runLater(() -> {
                var entrance = (javafx.animation.Animation) next.getProperties().get("entrance");
                duration.complete(entrance == null ? 0.0 : entrance.getTotalDuration().toMillis());
            }));
            return null;
        });
        signIn();
        assertEquals(expectedMillis, duration.get(10, TimeUnit.SECONDS), .01);
    }

    @org.junit.jupiter.api.Tag("capstone")
    @Test void capstoneOnlyOffersMasterPassword() throws Exception {
        prepareSignIn();
        open();
        assertFalse(context.auth.allowsDeviceLinks());
        assertFalse(fx(() -> node("signInHelp").isManaged() || node("otherMethods").isManaged()));
        signIn();
        press("openPreferences");
        press("privacyTab");
        assertFalse(fx(() -> node("manageUnlock").isManaged()));
        snapshot("capstone-privacy");
    }

    @org.junit.jupiter.api.Tag("personal")
    @Test void signInMethodsEnrollReopenUnlockAndDisable() throws Exception {
        prepareSignIn();
        open();
        until("method help", () -> node("signInHelp").isVisible());
        press("signInHelp");
        assertTrue(fx(() -> label("message").contains("Privacy")));
        signIn();
        press("openPreferences");
        press("privacyTab");
        press("manageUnlock");
        until("sign-in options", () -> node("applyLink") != null && !node("applyLink").isDisabled());
        snapshot("unlock-methods");
        press("selectGoogle");
        assertTrue(fx(() -> node("importClient").isVisible() && !node("applyLink").isManaged()));
        snapshot("unlock-google-setup");
        press("selectFile");
        type("linkPassword", "temporary test phrase");
        type("linkPin", "48106297");
        type("repeatPin", "48106297");
        press("applyLink");
        until("linked", () -> label("linkStatus").startsWith("Enabled"));
        assertTrue(fx(() -> !node("createPin").isManaged()));
        press("backMethods");
        press("cancelPreferences");
        close();
        open();
        until("key file sign-in", () -> node("otherMethods").isVisible());
        assertFalse(fx(() -> node("byGoogle").isManaged()));
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        checkUnlockLayout("unlock-linked");
        press("byKey");
        assertFalse(fx(() -> node("passwordRow").isManaged()));
        press("restoreBackup");
        assertTrue(fx(() -> node("passwordRow").isManaged()));
        press("byKey");
        snapshot("unlock-file");
        type("unlockPin", "98106297");
        press("submit");
        until("invalid PIN", () -> label("message").contains("Invalid PIN"));
        assertTrue(fx(() -> ((PasswordField) node("unlockPin")).getText().isEmpty()));
        type("unlockPin", "48106297");
        press("submit");
        until("unlocked by key", () -> node("add") != null && !node("add").isDisabled());
        press("openPreferences");
        press("privacyTab");
        press("manageUnlock");
        until("linked file", () -> node("applyLink") != null && !node("applyLink").isDisabled()
                && !node("createPin").isManaged());
        type("linkPassword", "temporary test phrase");
        press("applyLink");
        until("disabled", () -> label("linkStatus").startsWith("Disabled"));
        close();
        open();
        until("revoked", () -> node("signInHelp").isVisible());
        assertFalse(fx(() -> node("otherMethods").isManaged()));
        signIn();
    }

    @Test void unlockContoursAndPasswordVisibility() throws Exception {
        prepareSignIn();
        open();
        checkUnlockLayout("p2-unlock");
        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            stage.requestFocus();
            node("password").requestFocus();
            return null;
        });
        until("password focus", () -> node("password").isFocused());
        capsLock.set(true);
        fx(() -> {
            node("password").fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", KeyCode.CAPS,
                    false, false, false, false));
            assertTrue(node("capsWarning").isVisible());
            return null;
        });
        checkUnlockLayout("p2-caps");
        capsLock.set(false);
        fx(() -> {
            node("username").requestFocus();
            assertFalse(node("capsWarning").isVisible());
            return null;
        });
        type("password", "sample input");
        assertTrue(fx(() -> renderedPassword(false)), "masked initially");
        press("showPassword");
        assertTrue(fx(() -> renderedPassword(true)), "show renders the existing value");
        key("password", KeyCode.ESCAPE);
        assertTrue(fx(() -> renderedPassword(false)), "escape hides the existing value");
        press("showPassword");
        type("password", "sample edit");
        press("showPassword");
        assertTrue(fx(() -> renderedPassword(false)), "hide after editing");
        press("showPassword");
        fx(() -> {
            stage.setIconified(true);
            assertTrue(renderedPassword(false), "minimize hides immediately");
            stage.setIconified(false);
            return null;
        });
        checkUnlockMotion(215);
    }

    @Test void pearlUnlockWithMotionOff() throws Exception {
        prepareSignIn();
        Files.writeString(temp.resolve("vault/.preferences-v1"),
                "\ntheme=PEARL\ntextSize=17\nmotion=OFF\nrevealSeconds=5\n", java.nio.file.StandardOpenOption.APPEND);
        open();
        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            assertFalse(stage.getScene().getRoot().getProperties().containsKey("entrance"));
            assertFalse(node("form").getProperties().containsKey("entrance"));
            return null;
        });
        checkUnlockLayout("p2-pearl");
        type("password", "sample input");
        press("showPassword");
        assertTrue(fx(() -> renderedPassword(true)));
        until("timer masks password with motion off", () -> renderedPassword(false));
        checkUnlockMotion(0);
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
        deleteItem();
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
        deleteItem();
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

    private void waitForGroup(String expected) throws Exception {
        until("category details", () -> node("categoryDetails") != null && node("categoryDetails").isVisible()
                && node("groupName") != null && !node("newCategory").isDisabled() && label("groupName").equals(expected));
    }

    private void waitForItems(int expected) throws Exception {
        until("item list", () -> node("table") != null && !table().isDisabled()
                && table().getItems().size() == expected && !node("overlay").isVisible());
    }

    private void waitForNote(String title) throws Exception {
        until("note details", () -> node("detailsHeading") != null
                && node("note") instanceof Label && node("title") instanceof Label
                && label("detailsHeading").equals("Secure note") && label("title").equals(title));
    }

    @Test void categoriesAndSecureNotes() throws Exception {
        registerAndSignIn();
        press("addCategory");
        until("new category form from the sidebar", () -> node("name") instanceof TextField);
        type("name", " Work ");
        press("save");
        until("duplicate category", () -> label("message").contains("already exists"));
        type("name", "Fieldwork");
        type("description", "Trip planning, research notes and field accounts.");
        key("description", KeyCode.TAB);
        assertTrue(fx(() -> stage.getScene().getFocusOwner() == node("cancel")));
        key("save", KeyCode.ENTER);
        waitForGroup("Fieldwork");
        assertTrue(fx(() -> node("categories").lookupAll(".button").stream()
                .anyMatch(button -> button.getAccessibleText().startsWith("Fieldwork,"))));
        press("editCategory");
        type("name", "Discarded change");
        key("name", KeyCode.ESCAPE);
        until("cancel category edit", () -> !node("overlay").isVisible());
        waitForGroup("Fieldwork");
        press("showGroup");
        waitForItems(0);
        press("add");
        Category group = fx(() -> (Category) ((ComboBox<?>) node("category")).getValue());
        assertEquals("Fieldwork", group.name());
        type("title", "Field archive");
        type("website", "https://archive.example");
        type("login", "demo@example.test");
        type("password", "fixture value");
        press("save");
        waitForItems(1);
        press("notes");
        waitForItems(0);
        until("notes placeholder", () -> node("emptyAction") != null && label("emptyTitle").contains("first note"));
        snapshot("notes-empty");
        press("emptyAction");
        type("title", "Packing list");
        category("category", group);
        type("note", "   \n");
        press("save");
        assertTrue(fx(() -> !label("message").isBlank()));
        String body = "  Friday field visit\n\nBring the following\n\n• Notebook and pencils\n• Trail map\n• Water bottle\n\nMeet at the north gate.  \n";
        type("note", body);
        assertTrue(fx(() -> label("message").isBlank()));
        snapshot("note-editor");
        press("save");
        waitForNote("Packing list");
        assertTrue(fx(() -> body.substring(2).equals(label("note"))));
        assertFalse(fx(() -> node("credentials").isVisible()));
        type("search", "north gate");
        waitForItems(0);
        type("search", "packing");
        waitForNote("Packing list");
        press("edit");
        assertTrue(fx(() -> body.equals(((TextArea) node("note")).getText())));
        String revised = body + "\nCheck the weather before leaving.  ";
        type("title", "Field visit checklist");
        type("note", revised);
        key("note", KeyCode.ENTER, true);
        waitForNote("Field visit checklist");
        category("filter", group);
        waitForNote("Field visit checklist");
        press("manage");
        waitForGroup("Fieldwork");
        assertEquals("1", fx(() -> label("loginCount")));
        assertEquals("1", fx(() -> label("noteCount")));
        press("editCategory");
        type("name", "Research");
        type("description", "Field visits, project accounts and research notes.");
        press("save");
        waitForGroup("Research");
        snapshot("categories");
        press("back");
        waitForNote("Field visit checklist");
        assertEquals("Research", fx(() -> label("category")));
        assertEquals("Research", fx(() -> ((ComboBox<?>) node("filter")).getValue().toString()));
        snapshot("secure-notes");
        assertTrue(fx(() -> table().getColumns().stream().mapToDouble(TableColumn::getWidth).sum()
                <= table().getWidth() + 1), "All columns should fit after returning to the list");
        press("all");
        waitForItems(2);
        assertTrue(fx(() -> table().getItems().stream().allMatch(i -> i.category().name().equals("Research"))));
        fx(() -> {
            table().getSelectionModel().select(table().getItems().stream()
                    .filter(i -> i.type() == EntryType.NOTE).findFirst().orElseThrow());
            return null;
        });
        waitForNote("Field visit checklist");
        snapshot("mixed-vault");
        Category renamed = fx(() -> table().getItems().getFirst().category());
        category("filter", renamed);
        waitForItems(2);
        press("manage");
        waitForGroup("Research");
        press("deleteCategory");
        assertTrue(fx(() -> label("impact").contains("2 items")));
        snapshot("category-delete");
        press("cancel");
        waitForGroup("Research");
        press("deleteCategory");
        press("confirmCategoryDelete");
        waitForGroup("Personal");
        press("back");
        waitForItems(2);
        assertEquals(Category.ALL, fx(() -> ((ComboBox<?>) node("filter")).getValue()));
        assertTrue(fx(() -> table().getItems().stream().allMatch(i -> i.category().equals(Category.NONE))));
        press("notes");
        waitForNote("Field visit checklist");
        var oldNote = fx(() -> (Label) node("note"));
        press("logout");
        until("logged out", () -> node("submit") != null);
        assertEquals("", fx(oldNote::getText));
        assertTrue(fx(() -> node("note") == null && node("categoryTable") == null));
        signIn();
        press("notes");
        waitForNote("Field visit checklist");
        assertTrue(fx(() -> revised.substring(2).equals(label("note"))));
        press("edit");
        assertTrue(fx(() -> revised.equals(((TextArea) node("note")).getText())));
        press("cancel");
        waitForNote("Field visit checklist");
        assertEquals("Uncategorized", fx(() -> label("category")));
        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            return null;
        });
        until("narrow vault", () -> node("view").isVisible());
        press("view");
        waitForNote("Field visit checklist");
        press("edit");
        type("note", "Example line\n".repeat(550));
        key("note", KeyCode.TAB);
        assertTrue(fx(() -> stage.getScene().getFocusOwner() == node("cancel")));
        snapshot("note-long");
        assertTrue(fx(() -> node("save").localToScene(node("save").getBoundsInLocal()).getMaxY()
                <= stage.getScene().getHeight()));
        press("save");
        waitForItems(1);
        press("view");
        waitForNote("Field visit checklist");
        snapshot("note-long-details");
        deleteItem();
        press("confirmDelete");
        waitForItems(0);
        assertEquals("0 notes", fx(() -> label("counter")));
        press("all");
        waitForItems(1);
        assertEquals(EntryType.LOGIN, fx(() -> table().getItems().getFirst().type()));
    }

    @Test void categoryContextMenuPinsRenamesAndDeletes() throws Exception {
        open();
        // Recreate only the original starter rows in this temporary database.
        try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + temp.resolve("vault/vault.db").toUri());
             var insert = connection.prepareStatement("INSERT INTO categories(id, name) VALUES (4, 'Finance'), (5, 'Social')")) {
            assertEquals(2, insert.executeUpdate());
        }
        type("username", "Demo");
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("sign in", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        signIn();
        assertEquals(java.util.List.of("Personal", "Work", "Education"), fx(this::sidebarCategoryNames));
        fx(() -> {
            Button education = sidebarCategory("Education");
            var bounds = education.localToScreen(education.getBoundsInLocal());
            education.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    5, 5, bounds.getMinX() + 5, bounds.getMinY() + 5, false, null));
            return null;
        });
        until("category context menu", () -> sidebarCategory("Education").getContextMenu().isShowing());
        useCategoryOption("Education", "Pin to top");
        assertEquals(java.util.List.of("Education", "Personal", "Work"), fx(this::sidebarCategoryNames));
        assertTrue(fx(() -> sidebarCategory("Education").getAccessibleText().endsWith(", pinned")));
        close();
        open();
        signIn();
        assertEquals("Education", fx(this::sidebarCategoryNames).getFirst());
        useCategoryOption("Education", "Rename…");
        until("rename category", () -> node("name") instanceof TextField);
        type("name", "Study");
        press("save");
        waitForGroup("Study");
        assertEquals("Study", fx(this::sidebarCategoryNames).getFirst());
        useCategoryOption("Study", "Unpin");
        assertEquals(java.util.List.of("Personal", "Work", "Study"), fx(this::sidebarCategoryNames));
        useCategoryOption("Study", "Delete…");
        until("confirm category deletion", () -> node("confirmCategoryDelete") != null);
        press("confirmCategoryDelete");
        until("deleted category", () -> sidebarCategoryNames().equals(java.util.List.of("Personal", "Work")));
        assertTrue(fx(() -> ((TableView<?>) node("categoryTable")).getItems().stream()
                .anyMatch(row -> row.toString().equals("Finance"))));
    }

    private java.util.List<String> sidebarCategoryNames() {
        return ((javafx.scene.layout.VBox) node("categories")).getChildren().stream()
                .map(child -> ((Category) child.getUserData()).name()).toList();
    }

    private Button sidebarCategory(String name) {
        return ((javafx.scene.layout.VBox) node("categories")).getChildren().stream()
                .filter(child -> ((Category) child.getUserData()).name().equals(name))
                .map(Button.class::cast).findFirst().orElseThrow();
    }

    private void useCategoryOption(String category, String option) throws Exception {
        fx(() -> {
            var menu = sidebarCategory(category).getContextMenu();
            var action = menu.getItems().stream().filter(item -> option.equals(item.getText())).findFirst().orElseThrow();
            menu.hide();
            action.fire();
            return null;
        });
    }

    private void dropCategory(String from, String onto, boolean allowed) throws Exception {
        fx(() -> {
            Button source = sidebarCategory(from);
            Button target = sidebarCategory(onto);
            assertNotNull(source.getOnDragDetected());
            target.fireEvent(new MouseDragEvent(MouseDragEvent.MOUSE_DRAG_ENTERED, 1, 1, 1, 1,
                    MouseButton.PRIMARY, 1, false, false, false, false, true, false, false,
                    false, false, null, source));
            assertEquals(allowed, target.getStyleClass().contains("drop-target"));
            target.fireEvent(new MouseDragEvent(MouseDragEvent.MOUSE_DRAG_RELEASED, 1, 1, 1, 1,
                    MouseButton.PRIMARY, 1, false, false, false, false, false, false, false,
                    false, false, null, source));
            assertFalse(target.getStyleClass().contains("drop-target"));
            return null;
        });
    }

    private void toggle(String id) throws Exception {
        fx(() -> {
            ((CheckBox) node(id)).fire();
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private <T> void choose(String id, T value) throws Exception {
        fx(() -> {
            ((ComboBox<T>) node(id)).setValue(value);
            return null;
        });
    }

    private void setup(boolean tour) throws Exception {
        open(BackupController::chooseFile, tour, true);
        type("username", "Demo");
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("registered", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        type("password", "temporary test phrase");
        press("submit");
        until("setup", () -> node("savePreferences") != null);
        assertNotSame(stage, fx(this::activeWindow));
        assertEquals(javafx.stage.Modality.WINDOW_MODAL, fx(() -> activeWindow().getModality()));
        assertFalse(fx(() -> stage.getScene().lookup("#workspace").isVisible()));
        assertTrue(fx(() -> node("settingsTabs").isDisabled() && !node("settingsTabs").isVisible()));
        assertEquals("Continue", fx(() -> ((Button) node("savePreferences")).getText()));
        assertFalse(fx(() -> node("stepProgress").isVisible() || node("previewRow").isManaged()));
    }

    private void manualSetup(boolean tour) throws Exception {
        setup(tour);
        press("savePreferences");
        if (tour) {
            until("first tour", () -> node("tourSkip") != null);
            press("tourSkip");
        }
        until("dashboard loaded", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        assertNull(fx(() -> node("tourStep")));
        press("openPreferences");
        press("guidedSetup");
        assertStep(1, "Appearance");
    }

    private void assertStep(int number, String title) throws Exception {
        assertEquals("Step " + number + " of 4", fx(() -> label("preferencesStep")));
        assertEquals(title, fx(() -> label("stepTitle")));
        assertEquals(number == 4 ? "Finish setup" : "Next", fx(() -> ((Button) node("savePreferences")).getText()));
        var pages = java.util.List.of("stylePage", "workspacePage", "privacyPage", "generatorPage");
        for (int i = 0; i < pages.size(); i++) {
            String id = pages.get(i);
            assertEquals(i == number - 1, fx(() -> node(id).isVisible() && node(id).isManaged()));
        }
        assertEquals(number != 1, fx(() -> node("previousStep").isVisible()));
    }

    private void dragBlock(String from, String onto, boolean allowed) throws Exception {
        fx(() -> {
            Node source = node(from), target = node(onto);
            assertNotNull(source.getOnDragDetected());
            target.fireEvent(new MouseDragEvent(MouseDragEvent.MOUSE_DRAG_ENTERED, 1, 1, 1, 1,
                    MouseButton.PRIMARY, 1, false, false, false, false, true, false, false,
                    false, false, null, source));
            assertEquals(allowed, target.getStyleClass().contains("drop-here"));
            target.fireEvent(new MouseDragEvent(MouseDragEvent.MOUSE_DRAG_RELEASED, 1, 1, 1, 1,
                    MouseButton.PRIMARY, 1, false, false, false, false, false, false, false,
                    false, false, null, source));
            return null;
        });
    }

    @Test void previewIsReadOnlyAndHistoryBelongsToOneDraft() throws Exception {
        setup(false);
        press("savePreferences");
        until("dashboard ready", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        editDashboard();
        assertTrue(fx(() -> node("undoLayout").isDisabled() && node("redoLayout").isDisabled()));
        press("presetFOCUS");
        assertNull(fx(() -> node("blockSECURITY")));
        press("hideACTIONS");
        key("cancelLayout", KeyCode.Z, true);
        assertNotNull(fx(() -> node("blockACTIONS")));
        key("cancelLayout", KeyCode.Y, true);
        assertNull(fx(() -> node("blockACTIONS")));
        press("undoLayout");
        press("presetORGANIZE");
        assertTrue(fx(() -> node("redoLayout").isDisabled()));
        press("resetLayout");
        press("undoLayout");
        press("redoLayout");
        assertTrue(fx(() -> node("presetCLASSIC").getStyleClass().contains("chosen")));
        press("undoLayout");
        press("previewLayout");
        until("draft preview", () -> node("categoryRows") != null && node("layoutPreview").isVisible());
        assertTrue(fx(() -> node("dashLock").isDisabled() && node("dashLogin").isDisabled()
                && node("board").isMouseTransparent()));
        assertEquals(DashboardLayout.DEFAULT, context.dashboard.current());
        assertFalse(Files.exists(temp.resolve("vault/.dashboard-v1")));
        key("previewLayout", KeyCode.ESCAPE);
        assertTrue(fx(() -> node("layoutScroll").isVisible() && !node("layoutPreview").isVisible()));
        press("previewLayout");
        press("cancelLayout");
        assertTrue(fx(() -> node("securityPanel") != null && !node("dashLogin").isDisabled()
                && !node("board").isMouseTransparent()));
        editDashboard();
        assertTrue(fx(() -> node("undoLayout").isDisabled()));
        press("presetFOCUS");
        press("previewLayout");
        press("saveLayout");
        until("preset saved", () -> node("layoutEditor") == null && node("actionsPanel") != null);
        assertEquals(Preset.FOCUS.layout(), context.dashboard.current());
        assertNull(fx(() -> node("metrics")));
        assertFalse(fx(() -> node("dashLock").isDisabled()));
        editDashboard();
        press("presetSECURITY");
        press("previewLayout");
        assertEquals("Checks on save", fx(() -> label("clearTotal")));
        key("previewLayout", KeyCode.L, true);
        until("locked in preview", () -> node("submit") != null && node("layoutEditor") == null);
        assertEquals(Preset.FOCUS.layout(), context.dashboard.current());
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("saved board after lock", () -> node("dashLock") != null && !node("dashLock").isDisabled());
        assertNull(fx(() -> node("securityPanel")));
    }

    @Test void dashboardLayoutEditsAndRestarts() throws Exception {
        setup(false);
        press("savePreferences");
        until("dashboard", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        press("dashNote");
        type("title", "Travel checklist");
        type("note", "Fictional itinerary.");
        category("category", new Category(2, "Work"));
        press("save");
        until("dashboard note", () -> "Secure notes, 1".equals(node("noteCard").getAccessibleText()));
        int total = 0;
        for (String title : java.util.List.of("Design files", "Campus portal", "Travel tickets")) {
            press("dashLogin");
            type("title", title);
            type("login", "demo@example.test");
            type("password", "fictional test value");
            type("website", "https://" + title.substring(0, title.indexOf(' ')).toLowerCase(java.util.Locale.ROOT) + ".example");
            category("category", total == 1 ? new Category(3, "Education") : new Category(1, "Personal"));
            press("save");
            String expected = "Logins, " + ++total;
            until("dashboard login", () -> expected.equals(node("loginCard").getAccessibleText()));
        }
        editDashboard();
        snapshot("dashboard-editor");
        press("hideRECENT");
        press("acrossBACKUP");
        press("cancelLayout");
        assertNotNull(fx(() -> node("recentPanel")));
        assertEquals(DashboardLayout.DEFAULT, context.dashboard.current());
        editDashboard();
        press("hideSECURITY");
        press("hideFAVORITES");
        press("hideSTARS");
        press("earlierNOTES");
        press("flipCounters");
        dragBlock("blockRECENT", "counterSlots", false);
        dragBlock("blockBACKUP", "blockRECENT", true);
        dragBlock("addBlockCATEGORIES", "rightSlots", true);
        press("addBlockACTIONS");
        press("earlierRECENT");
        press("previewLayout");
        snapshot("dashboard-preview");
        press("previewLayout");
        press("saveLayout");
        until("saved layout", () -> node("layoutEditor") == null && node("categoryRows") != null);
        var saved = context.dashboard.current();
        assertTrue(saved.below());
        assertEquals(java.util.List.of(Block.NOTES, Block.LOGINS), saved.counters());
        assertEquals(java.util.List.of(Block.RECENT, Block.BACKUP), saved.left());
        assertEquals(java.util.List.of(Block.CATEGORIES, Block.ACTIONS), saved.right());
        assertNull(fx(() -> node("securityPanel")));
        assertNull(fx(() -> node("starCard")));
        close();
        open();
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("reopened layout", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        assertEquals(saved, context.dashboard.current());
        assertTrue(fx(() -> ((javafx.scene.layout.VBox) node("board")).getChildren().getLast() == node("metrics")));
        assertTrue(fx(() -> node("backupPanel").getParent() == node("leftColumn")));
        assertTrue(fx(() -> node("categoriesPanel").getParent() == node("rightColumn")));
        assertNull(fx(() -> node("checkedTotal")));
        snapshot("dashboard-personal");
        press("dashGenerator");
        assertNotNull(fx(() -> node("generatorLength")));
        press("dashboard");
        until("dashboard after generator", () -> node("dashNote") != null && !node("dashNote").isDisabled());
        press("dashCategory");
        until("new category from quick actions", () -> node("name") instanceof TextField);
        press("cancel");
        press("dashboard");
        until("dashboard after categories", () -> node("dashNote") != null && !node("dashNote").isDisabled());
        fx(() -> {
            ((Button) ((javafx.scene.layout.VBox) node("categoryRows")).getChildren().get(1)).fire();
            return null;
        });
        waitForNote("Travel checklist");
        press("dashboard");
        until("return to dashboard", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        editDashboard();
        press("resetLayout");
        key("cancelLayout", KeyCode.L, true);
        until("locked with unsaved layout", () -> node("submit") != null && node("layoutEditor") == null);
        assertEquals(saved, context.dashboard.current());
    }

    @Test void dashboardEmptyAndFailedSave() throws Exception {
        setup(false);
        press("savePreferences");
        until("dashboard", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        press("openPreferences");
        press("pickGLACIER");
        choose("textSize", 16);
        press("savePreferences");
        until("saved", () -> node("preferencesCard") == null);
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        editDashboard();
        press("acrossSECURITY");
        press("addBlockACTIONS");
        snapshot("dashboard-editor-compact");
        press("resetLayout");
        for (Block block : Block.values()) {
            if (DashboardLayout.DEFAULT.contains(block)) press("hide" + block);
        }
        var blocked = Files.createDirectory(temp.resolve("vault/.dashboard-v1"));
        press("saveLayout");
        until("save error", () -> node("layoutError") != null && node("layoutError").isVisible());
        assertEquals(DashboardLayout.DEFAULT, context.dashboard.current());
        Files.delete(blocked);
        press("saveLayout");
        until("blank dashboard", () -> node("layoutEditor") == null && node("addDashBlocks") != null);
        assertNull(fx(() -> node("metrics")));
        assertNull(fx(() -> node("columns")));
        press("addDashBlocks");
        press("addBlockBACKUP");
        press("acrossBACKUP");
        press("saveLayout");
        until("one column", () -> node("layoutEditor") == null && node("backupPanel") != null);
        snapshot("dashboard-single");
        assertTrue(fx(() -> node("backupPanel").getBoundsInParent().getWidth()
                > node("columns").getBoundsInParent().getWidth() * .95));
        editDashboard();
        press("resetLayout");
        press("saveLayout");
        until("default restored", () -> node("layoutEditor") == null && node("checkedTotal") != null
                && "0".equals(label("checkedTotal")));
        assertEquals(DashboardLayout.DEFAULT, context.dashboard.current());
    }

    @Test void dashboardFavoritesAndCategoryStyle() throws Exception {
        setup(false);
        press("savePreferences");
        until("dashboard ready", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        assertEquals(Home.DASHBOARD, context.preferences.current().home());
        snapshot("dashboard-empty");
        press("dashNote");
        type("title", "Trip checklist");
        type("note", "A fictional itinerary.");
        category("category", new Category(1, "Personal"));
        press("save");
        until("note on dashboard", () -> "Secure notes, 1".equals(node("noteCard").getAccessibleText()));
        press("dashLogin");
        type("title", "Design archive");
        type("login", "demo@example.test");
        type("password", "fictional value");
        type("website", "https://archive.example");
        category("category", new Category(2, "Work"));
        press("save");
        until("login on dashboard", () -> "Logins, 1".equals(node("loginCard").getAccessibleText()));
        press("seeRecent");
        waitForItems(2);
        until("recent item", () -> node("detailStar") != null && node("title") instanceof Label && label("title").equals("Design archive"));
        press("detailStar");
        until("login starred", () -> node("detailStar").getStyleClass().contains("starred"));
        press("notes");
        waitForNote("Trip checklist");
        press("detailStar");
        until("both starred", () -> node("detailStar").getStyleClass().contains("starred"));
        press("showStars");
        waitForItems(2);
        assertEquals("Favorites", fx(() -> label("pageTitle")));
        useCategoryOption("Work", "Move up");
        until("reordered", () -> sidebarCategoryNames().getFirst().equals("Work"));
        useCategoryOption("Work", "Pin to top");
        dropCategory("Personal", "Work", false);
        dropCategory("Education", "Personal", true);
        until("reordered within group", () -> sidebarCategoryNames().equals(
                java.util.List.of("Work", "Education", "Personal")));
        useCategoryOption("Work", "Unpin");
        useCategoryOption("Work", "Customize…");
        until("customize", () -> node("iconCODE") != null);
        press("iconCODE");
        press("tone4");
        snapshot("customize");
        press("save");
        waitForGroup("Work");
        close();
        open();
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("dashboard reopened", () -> node("starCard") != null
                && "Favorites, 2".equals(node("starCard").getAccessibleText()) && label("checkedTotal").equals("1"));
        assertEquals(java.util.List.of("Work", "Education", "Personal"), fx(this::sidebarCategoryNames));
        var style = context.library.current().style(new Category(2, "Work"));
        assertEquals(4, style.tone());
        assertEquals("CODE", style.symbol().name());
        fx(() -> { ((Button) node("favoriteTiles").lookup(".favorite-tile")).fire(); return null; });
        until("favorite opened", () -> node("detailStar") != null);
        press("detailStar");
        until("star removed", () -> "Favorites, 1".equals(node("starCard").getAccessibleText()));
        press("close");
        press("starCard");
        waitForItems(1);
        press("dashboard");
        until("loaded", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        press("loginCard");
        waitForItems(1);
        assertEquals(EntryType.LOGIN, fx(() -> table().getItems().getFirst().type()));
        press("dashboard");
        until("loaded again", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        press("openPreferences");
        press("pickGLACIER");
        toggle("liveScenery");
        choose("textSize", 16);
        press("privacyTab");
        toggle("hideOwner");
        press("workspaceTab");
        toggle("showWebsites");
        press("savePreferences");
        until("preview applied", () -> node("preferencesCard") == null);
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        assertFalse(context.preferences.current().liveScenery());
        assertEquals("Personal vault", fx(() -> label("welcome")));
        assertTrue(fx(() -> node("dashboardPage").lookupAll(".label").stream()
                .noneMatch(n -> n instanceof Label l && l.getText() != null && l.getText().contains("archive.example"))));
        checkCompactBackupWarning("dashboard-compact");
        key("dashNote", KeyCode.L, true);
        until("dashboard locked", () -> node("submit") != null && node("dashboardPage") == null);
    }

    private void checkCompactBackupWarning(String screenshot) throws Exception {
        until("minimum dashboard size", () -> stage.getWidth() <= 1025 && stage.getHeight() <= 701);
        snapshot(screenshot);
        assertTrue(fx(() -> {
            Label warning = (Label) node("backupDate");
            return warning.isVisible() && warning.getGraphic() != null && !warning.isTextTruncated()
                    && warning.getText().startsWith("No backup recorded");
        }), "The compact dashboard must display the full warning and its icon");
    }

    @Test void visualDetailsAndRevealCountdown() throws Exception {
        manualSetup(false);
        assertEquals(62, fx(() -> ((javafx.scene.layout.Region) node("previewRow")).getPrefHeight()).intValue());
        choose("density", Density.ROOMY);
        assertEquals(76, fx(() -> ((javafx.scene.layout.Region) node("previewRow")).getPrefHeight()).intValue());
        choose("density", Density.REGULAR);
        press("savePreferences");
        choose("startPage", Home.ALL_ITEMS);
        press("savePreferences");
        choose("revealTime", 5);
        press("savePreferences");
        assertTrue(fx(() -> label("setupSummary").contains("Hide after 5 sec")));
        press("savePreferences");
        until("workspace", () -> node("add") != null && !node("add").isDisabled());

        var work = new Category(2, "Work");
        var personal = new Category(1, "Personal");
        var study = new Category(3, "Education");
        press("addNote");
        type("title", "Trip checklist");
        type("note", "Hiking boots and a trail map.");
        category("category", personal);
        press("save");
        waitForNote("Trip checklist");
        assertTrue(fx(() -> ((Label) node("detailBadge")).getGraphic() != null));
        record Example(String title, String host, Category group) {}
        for (var example : java.util.List.of(
                new Example("Alpine mail", "mail", personal),
                new Example("Campus library", "library", study),
                new Example("Studio board", "board", work),
                new Example("Trail maps", "maps", personal),
                new Example("Design archive", "archive", work))) {
            press("add");
            type("title", example.title());
            type("website", "https://" + example.host() + ".example");
            type("login", "demo@example.test");
            type("password", example.group().equals(work) ? "fictional value" : "fictional " + example.host());
            type("note", "Shared workspace for the design team.");
            category("category", example.group());
            press("save");
            until("detail updated", () -> node("title") instanceof Label && label("title").equals(example.title()));
            assertTrue(fx(() -> ((Label) node("detailBadge")).getGraphic() instanceof javafx.scene.shape.SVGPath));
            assertTrue(fx(() -> node("category").getStyleClass().contains(ItemCells.tone(example.group()))));
        }
        waitForItems(6);
        press("detailStar");
        until("first favorite", () -> node("detailStar").getStyleClass().contains("starred"));
        fx(() -> { table().getSelectionModel().select(0); return null; });
        until("mail selected", () -> node("detailStar") != null && node("title") instanceof Label && label("title").equals("Alpine mail"));
        press("detailStar");
        until("second favorite", () -> node("detailStar").getStyleClass().contains("starred"));
        press("dashboard");
        until("counts", () -> node("checkedTotal") != null && label("checkedTotal").equals("5"));
        until("notification hidden", () -> !node("toast").isVisible());
        snapshot("dashboard");
        press("seeRecent");
        until("recent selection", () -> node("reveal") != null && label("title").equals("Design archive"));
        snapshot("workspace");
        // Wait for real FX pulses without taking a timeout screenshot while the password is visible.
        var countedDown = new CountDownLatch(1);
        var masked = new CountDownLatch(1);
        fx(() -> {
            var button = (Button) node("reveal");
            button.textProperty().addListener((_, _, value) -> {
                if (value.startsWith("Hide ") && !value.equals("Hide 5s")) countedDown.countDown();
                if (value.equals("Show")) masked.countDown();
            });
            button.fire();
            assertEquals("Hide 5s", button.getText());
            return null;
        });
        assertTrue(countedDown.await(6, TimeUnit.SECONDS));
        assertTrue(masked.await(10, TimeUnit.SECONDS));
        assertTrue(fx(() -> label("password").equals("•".repeat(10))));
        assertEquals("Show", fx(() -> ((Button) node("reveal")).getText()));
        press("openGenerator");
        press("length16");
        assertEquals("16", fx(() -> ((TextField) node("generatorLength")).getText()));
        press("generate");
        until("visible result", () -> !node("copyGenerated").isDisabled()
                && label("generated").length() == 16 && !label("generated").contains("•"));
        assertTrue(fx(() -> ((Button) node("toggleGenerated")).getText().startsWith("Hide ")));
        press("toggleGenerated");
        assertTrue(fx(() -> label("generated").equals("•".repeat(16))));
        assertEquals("Show", fx(() -> ((Button) node("toggleGenerated")).getText()));
    }

    @Test void setupPreviewSaveRestartAndReset() throws Exception {
        manualSetup(true);
        snapshot("personalize");
        press("pickDUSK");
        press("pickROSE");
        press("previewMotion");
        snapshot("dusk");
        press("pickSOLSTICE");
        press("pickAUTO");
        snapshot("solstice");
        press("pickGLACIER");
        choose("motionStyle", Motion.OFF);
        choose("density", Density.COMPACT);
        choose("textSize", 16);
        toggle("rounded");
        assertTrue(fx(() -> node("preferencesCard").getStyleClass().contains("glacier")));
        assertFalse(fx(() -> node("preferencesCard").getStyleClass().contains("animated")));
        assertTrue(fx(() -> node("previewMotion").isDisabled()));
        key("savePreferences", KeyCode.ENTER);
        assertStep(2, "Workspace");
        press("previousStep");
        assertStep(1, "Appearance");
        assertTrue(fx(() -> node("pickGLACIER").getStyleClass().contains("chosen")));
        press("savePreferences");
        assertStep(2, "Workspace");
        press("pickSTAR");
        choose("startPage", Home.SECURE_NOTES);
        choose("defaultSort", Sort.REVERSE_TITLE);
        toggle("previewDetails");
        toggle("showCounts");
        toggle("showWebsites");
        snapshot("preferences-workspace");
        press("savePreferences");
        assertStep(3, "Privacy");
        choose("revealTime", 5);
        choose("clipboardTime", 15);
        choose("idleTime", 2);
        toggle("hideOwner");
        toggle("minimizeLock");
        snapshot("preferences-privacy");
        press("savePreferences");
        assertStep(4, "Generator");
        assertTrue(context.preferences.configured());
        fx(() -> { ((Slider) node("presetLength")).setValue(28); return null; });
        for (String id : java.util.List.of("presetUpper", "presetLower", "presetDigits", "presetSymbols")) toggle(id);
        press("savePreferences");
        assertTrue(fx(() -> label("preferencesStatus").startsWith("Select at least one")));
        toggle("presetUpper");
        toggle("presetDigits");
        snapshot("preferences-generator");
        press("savePreferences");
        until("settings saved", () -> activeWindow() == stage);
        assertNull(fx(() -> node("tourNext")));
        until("notes home", () -> node("savePreferences") == null && !node("add").isDisabled());
        assertEquals("Secure notes", fx(() -> label("pageTitle")));
        assertEquals("Private", fx(() -> label("owner")));
        assertTrue(fx(() -> node("view").isVisible()));
        var saved = context.preferences.current();
        assertEquals(2, saved.lockMinutes());
        assertEquals(15, saved.clipboardSeconds());
        assertEquals(Theme.GLACIER, saved.theme());
        assertEquals(Avatar.STAR, saved.avatar());
        assertEquals(51, fx(() -> table().getFixedCellSize()).intValue());
        assertFalse(Files.readString(temp.resolve("vault/.preferences-v1")).contains("Demo"));
        close();
        open(BackupController::chooseFile, true, true);
        assertEquals(saved, context.preferences.current());
        snapshot("glacier-login");
        signIn();
        assertNull(fx(() -> node("preferencesCard")));
        assertNull(fx(() -> node("tourNext")));
        assertEquals("Secure notes", fx(() -> label("pageTitle")));
        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            return null;
        });
        snapshot("glacier");
        key("search", KeyCode.COMMA, true);
        snapshot("preferences-compact");
        press("resetPreferences");
        press("cancelPreferences");
        assertEquals(saved, context.preferences.current());
        assertTrue(fx(() -> node("shell").getStyleClass().contains("glacier")));
        press("openGenerator");
        assertEquals("28", fx(() -> ((TextField) node("generatorLength")).getText()));
        assertFalse(fx(() -> ((CheckBox) node("symbols")).isSelected()));
        snapshot("glacier-generator");
        press("generate");
        until("generated", () -> !node("toggleGenerated").isDisabled());
        press("toggleGenerated");
        until("hidden again", () -> label("generated").equals("•".repeat(24)));
        press("openPreferences");
        press("resetPreferences");
        press("savePreferences");
        until("reset applied", () -> node("preferencesCard") == null);
        assertEquals(Preferences.DEFAULT, context.preferences.current());
        key("generatorLength", KeyCode.L, true);
        until("shortcut lock", () -> node("submit") != null);
        assertNull(fx(() -> node("generated")));
    }

    @Test void glassPreviewCanBeCancelledAndBackdropCanBeDisabled() throws Exception {
        registerAndSignIn();
        until("glass workspace", () -> node("glassBackdrop") != null && node("glassBackdrop").isVisible());
        assertTrue(fx(() -> node("glassBackdrop").isMouseTransparent()));
        press("dashboard");
        until("empty dashboard", () -> node("dashSearch") != null && !node("dashLogin").isDisabled());
        until("first login prompt", () -> node("firstLogin") != null);
        assertTrue(fx(() -> node("shelves").isVisible() && node("all").getLayoutY() == node("showStars").getLayoutY()
                && node("notes").getLayoutY() > node("all").getLayoutY()));
        snapshot("glass-empty");
        press("firstLogin");
        until("new login draft", () -> node("save") != null && node("title") instanceof TextField);
        press("cancel");
        until("no record created", () -> !node("overlay").isVisible() && node("firstLogin") != null);
        press("openPreferences");
        snapshot("glass-settings");
        press("pickAURORA");
        assertFalse(fx(() -> node("glassBackdrop").isManaged()));
        press("cancelPreferences");
        until("restore glass", () -> node("preferencesCard") == null && node("glassBackdrop").isVisible());
        press("openPreferences");
        toggle("landscape");
        toggle("rounded");
        choose("motionStyle", Motion.OFF);
        choose("textSize", 17);
        press("savePreferences");
        until("plain workspace", () -> node("preferencesCard") == null && !node("glassBackdrop").isVisible());
        close();
        open();
        assertEquals(Theme.GLASS, context.preferences.current().theme());
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        checkUnlockLayout("glass-large");
        assertTrue(fx(() -> node("vaultDial") instanceof javafx.scene.canvas.Canvas && !node("poster").isManaged()));
        signIn();
        until("plain settings persist", () -> node("shell").getStyleClass().contains("square")
                && !node("shell").getStyleClass().contains("animated") && !node("glassBackdrop").isManaged());
        press("dashboard");
        checkCompactBackupWarning("glass-compact");
        assertTrue(fx(() -> node("shelves").lookupAll(".shelf-title").stream()
                .allMatch(n -> n instanceof Label title && !title.isTextTruncated())));
        for (String id : java.util.List.of("quickTour", "openActions", "dashNote", "dashLogin")) {
            assertFalse(fx(() -> ((Labeled) node(id)).isTextTruncated()), id);
        }
    }

    @Test void setupCloseLockAndReopen() throws Exception {
        setup(false);
        assertTrue(fx(() -> node("pickGLASS").getStyleClass().contains("chosen")));
        snapshot("glass-theme");
        press("pickDUSK");
        snapshot("p1-theme");
        fx(() -> {
            var wizard = activeWindow();
            wizard.fireEvent(new javafx.stage.WindowEvent(wizard, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
            return null;
        });
        until("skipped theme", () -> activeWindow() == stage && node("dashLogin") != null);
        assertTrue(context.preferences.configured());
        assertEquals(Theme.GLASS, context.preferences.current().theme());
        press("logout");
        until("sign in after skip", () -> node("submit") != null);
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("no automatic setup", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        assertNull(fx(() -> node("savePreferences")));
        press("openPreferences");
        press("guidedSetup");
        key("savePreferences", KeyCode.L, true);
        until("setup locked", () -> node("submit") != null);
        assertSame(stage, fx(this::activeWindow));
    }

    @Test void completeSetupSortAndShortcuts() throws Exception {
        manualSetup(false);
        press("savePreferences");
        choose("startPage", Home.ALL_ITEMS);
        for (int i = 0; i < 3; i++) press("savePreferences");
        until("defaults", () -> node("preferencesCard") == null && node("add") != null && !node("add").isDisabled());
        assertEquals(Preferences.DEFAULT, context.preferences.current());
        assertTrue(context.preferences.configured());
        press("openPreferences");
        assertSame(stage, fx(this::activeWindow));
        press("privacyTab");
        assertTrue(fx(() -> node("privacyPage").isVisible()));
        press("guidedSetup");
        assertNotSame(stage, fx(this::activeWindow));
        assertStep(1, "Appearance");
        press("pickDUSK");
        key("savePreferences", KeyCode.ESCAPE);
        until("cancel second setup", () -> activeWindow() == stage && node("preferencesCard") == null);
        assertEquals(Preferences.DEFAULT, context.preferences.current());
        for (String title : java.util.List.of("Alpine", "Forest", "River")) {
            key("search", KeyCode.N, true);
            type("title", title);
            type("login", "Demo");
            type("password", "fictional value");
            press("save");
            until("new detail", () -> node("reveal") != null && label("title").equals(title));
        }
        choose("sortOrder", Sort.REVERSE_TITLE);
        until("descending", () -> table().getItems().getFirst().title().equals("River"));
        key("table", KeyCode.F, true);
        assertTrue(fx(() -> stage.getScene().getFocusOwner() == node("search")));
        type("search", "Forest");
        waitForItems(1);
        press("clearSearch");
        waitForItems(3);
        key("search", KeyCode.K, true);
        until("quick actions", () -> node("actionSearch") != null);
        snapshot("quick-actions");
        type("actionSearch", "not-an-action");
        assertTrue(fx(() -> ((ListView<?>) node("actionResults")).getItems().isEmpty()));
        type("actionSearch", "generator");
        key("actionSearch", KeyCode.ENTER);
        until("generator command", () -> node("generatorLength") != null);
        press("openActions");
        key("actionSearch", KeyCode.ESCAPE);
        until("return to generator", () -> node("actionSearch") == null && node("generatorLength") != null);
        press("all");
        waitForItems(3);
        press("openPreferences");
        press("pickSOLSTICE");
        choose("motionStyle", Motion.FADE);
        press("savePreferences");
        until("theme applied", () -> node("preferencesCard") == null && node("reveal") != null);
        snapshot("solstice-workspace");
        press("openPreferences");
        until("Dusk theme available", () -> node("pickDUSK") instanceof Button button && !button.isDisabled());
        press("pickDUSK");
        press("savePreferences");
        until("dark theme", () -> node("preferencesCard") == null && node("reveal") != null);
        snapshot("dusk-workspace");
        press("openPreferences");
        until("scenic header control", () -> node("landscape") instanceof CheckBox);
        toggle("landscape");
        press("savePreferences");
        until("simple header", () -> !node("masthead").getStyleClass().contains("scenic")
                && node("preferencesCard") == null);
        snapshot("simple-header");
    }

    @Test void idleAndMinimizeRespectInputAndStopOnClose() throws Exception {
        var now = new java.util.concurrent.atomic.AtomicLong();
        var clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { throw new UnsupportedOperationException(); }
            @Override public java.time.Instant instant() { return java.time.Instant.ofEpochMilli(now.get()); }
        };
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var idle = new javafx.beans.property.ReadOnlyBooleanWrapper();
        var allowed = new AtomicBoolean(false);
        var root = fx(javafx.scene.layout.StackPane::new);
        var guard = fx(() -> new SessionLock(clock, root, idle.getReadOnlyProperty(), Preferences.DEFAULT,
                () -> { calls.incrementAndGet(); return allowed.get(); }));
        try {
            fx(() -> {
                idle.set(true);
                assertEquals(0, calls.get());
                idle.set(false);
                now.set(590_000);
                root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, false));
                now.set(610_000);
                root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, false));
                assertEquals(0, calls.get());
                now.set(1_210_000);
                root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, false));
                assertEquals(1, calls.get());
                allowed.set(true);
                return null;
            });
            for (int i = 0; i < 100 && calls.get() < 2; i++) TimeUnit.MILLISECONDS.sleep(50);
            assertTrue(calls.get() >= 2);
        } finally {
            fx(() -> { guard.close(); return null; });
        }
        manualSetup(false);
        press("savePreferences");
        choose("startPage", Home.ALL_ITEMS);
        press("savePreferences");
        toggle("minimizeLock");
        press("savePreferences");
        press("savePreferences");
        until("minimize enabled", () -> node("preferencesCard") == null && !node("add").isDisabled());
        fx(() -> { stage.setIconified(true); return null; });
        until("locked on minimize", () -> node("submit") != null && node("table") == null);
    }

    @Test void firstSignInTourCanBeReopenedAfterCompletion() throws Exception {
        open(BackupController::chooseFile, true);
        type("username", "Demo");
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("sign in", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("automatic tour", () -> node("tourStep") != null);
        assertEquals("Step 1 of 6", fx(() -> label("tourStep")));
        checkTip("add");
        key("tourNext", KeyCode.ENTER);
        assertEquals("Keep private notes", fx(() -> label("tourTitle")));
        checkTip("notes");
        snapshot("quick-tour");
        press("tourBack");
        assertEquals("Step 1 of 6", fx(() -> label("tourStep")));
        for (String id : java.util.List.of("notes", "search", "openGenerator", "openBackup", "logout")) {
            key("tourNext", KeyCode.RIGHT);
            checkTip(id);
        }
        assertEquals("Step 6 of 6", fx(() -> label("tourStep")));
        press("tourNext");
        until("vault shown", () -> node("tourStep") == null && !node("add").isDisabled());
        close();
        open(BackupController::chooseFile, true);
        signIn();
        assertNull(fx(() -> node("tourStep")));
        press("quickTour");
        until("tour reopened", () -> node("tourStep") != null);
        key("tourNext", KeyCode.ESCAPE);
        until("tour skipped", () -> node("tourStep") == null && !node("add").isDisabled());
    }

    private void checkTip(String target) throws Exception {
        until("tour points at " + target, () -> {
            Node control = node(target), spot = node("tourSpot"), card = node("tourCard");
            var box = control.localToScene(control.getLayoutBounds());
            var focus = spot.localToScene(spot.getLayoutBounds());
            var panel = card.localToScene(card.getLayoutBounds());
            var arrow = (javafx.scene.shape.QuadCurve) node("tourArrow");
            return focus.contains(box) && focus.getWidth() <= box.getWidth() + 12
                    && !focus.intersects(panel) && panel.getMinY() >= 0 && panel.getMinX() >= 0
                    && panel.getMaxY() <= stage.getScene().getHeight() && panel.getMaxX() <= stage.getScene().getWidth()
                    && Math.min(Math.abs(arrow.getEndX() - focus.getMaxX()),
                                Math.abs(arrow.getEndY() - focus.getMaxY())) < 12
                    && !((Label) node("tourBody")).isTextTruncated() && !((Label) node("tourTitle")).isTextTruncated();
        });
    }

    @Test void dashboardTourStartsAfterThemeAndOpensDraft() throws Exception {
        setup(true);
        press("savePreferences");
        until("tour after theme", () -> activeWindow() == stage && node("tourStep") != null);
        checkTip("dashLogin");
        snapshot("tour-start");
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        until("compact stage", () -> stage.getScene().getWidth() <= 1024);
        checkTip("dashLogin");
        key("tourNext", KeyCode.RIGHT);
        checkTip("notes");
        press("tourNext");
        checkTip("dashSearch");
        snapshot("tour-search");
        key("tourNext", KeyCode.LEFT);
        checkTip("notes");
        press("tourBack");
        press("tourSpot");
        until("new draft", () -> node("tourStep") == null && node("save") != null);
        press("cancel");
        until("tour dismissed", () -> node("overlay") != null && !node("overlay").isVisible());
        assertFalse(context.needsTour());
        press("quickTour");
        press("tourNext");
        press("tourNext");
        key("tourNext", KeyCode.F, true);
        until("search from tour", () -> node("tourStep") == null && stage.getScene().getFocusOwner() == node("dashSearch"));
        press("quickTour");
        key("tourNext", KeyCode.L, true);
        until("locked from tour", () -> node("submit") != null);
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("dashboard again", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        assertNull(fx(() -> node("tourStep")));
    }

    @Test void compactTourRespectsOffAndRemembersSkip() throws Exception {
        prepareSignIn();
        Files.writeString(temp.resolve("vault/.preferences-v1"),
                "\ntheme=PEARL\ntextSize=17\nmotion=OFF\n", java.nio.file.StandardOpenOption.APPEND);
        open(BackupController::chooseFile, true);
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("first visible tour", () -> node("tourStep") != null);
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        checkTip("add");
        assertFalse(fx(() -> node("tourCard").getProperties().containsKey("entrance")
                || node("pointer").getProperties().containsKey("entrance")));
        press("tourSkip");
        waitForItems(0);
        assertFalse(context.needsTour());
        key("search", KeyCode.B, true);
        key("search", KeyCode.K, true);
        type("actionSearch", "Quick tour");
        key("actionSearch", KeyCode.ENTER);
        until("tour from palette", () -> node("tourStep") != null);
        for (int i = 0; i < 5; i++) press("tourNext");
        checkTip("logout");
        snapshot("tour-lock");
        press("tourSkip");
        close();
        open(BackupController::chooseFile, true);
        signIn();
        assertNull(fx(() -> node("tourStep")));
    }

    @Test void restoreFromUnlock() throws Exception {
        prepareSignIn();
        Path backup = temp.resolve("shadow-vault-backup.db");
        var other = new AppContext(temp.resolve("other/vault.db"), Clock.systemDefaultZone());
        try (other) {
            other.initialize();
            other.auth.register("Other", "another test phrase".toCharArray(), "another test phrase".toCharArray());
            var session = other.auth.login("Other", "another test phrase".toCharArray()).session();
            other.vault.create(session, new kg.ecla.shadowvault.model.NoteData("Restored note", Category.NONE, "Demo"));
            other.backup.create(session, backup);
            assertThrows(IllegalStateException.class, () -> other.backup.inspectAtSignIn(backup));
        }
        assertTrue(other.awaitClosed(10));
        var choice = new java.util.concurrent.atomic.AtomicReference<Path>();
        open((_, saving) -> {
            assertFalse(saving);
            return choice.get();
        });
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        press("restoreBackup");
        assertFalse(fx(() -> node("restorePreview").isVisible()));
        choice.set(Files.writeString(temp.resolve("bad.db"), "Invalid fixture"));
        press("restoreBackup");
        until("invalid backup rejected", () -> label("message").startsWith("Cannot read"));
        choice.set(backup);
        press("restoreBackup");
        until("confirm file", () -> node("restorePreview").isVisible());
        assertEquals(backup.getFileName().toString(), fx(() -> label("restoreName")));
        assertTrue(fx(() -> label("restoreInfo").contains("bytes") && !((Button) node("submit")).isDefaultButton()));
        checkUnlockLayout("p2-restore");
        key("restoreBackup", KeyCode.ESCAPE);
        assertFalse(fx(() -> node("restorePreview").isVisible()));
        press("restoreBackup");
        until("select again", () -> node("restorePreview").isVisible());
        type("username", "Other");
        type("password", "another test phrase");
        key("password", KeyCode.ENTER);
        assertFalse(fx(() -> node("submit").isDisabled()), "Enter must not start replacement");
        press("submit");
        until("current owner required", () -> label("message").equals("Invalid username or password"));
        assertTrue(fx(() -> node("restorePreview").isVisible() && node("table") == null));
        Path original = Files.copy(backup, temp.resolve("original.db"));
        Files.writeString(backup, "Changed after inspection");
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("changed file rejected", () -> node("message") != null && label("message").startsWith("Restore failed"));
        signIn();
        waitForItems(0);
        press("logout");
        until("locked again", () -> node("restoreBackup") != null);
        Files.copy(original, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        press("restoreBackup");
        until("ready to replace", () -> node("restorePreview").isVisible());
        type("username", "Demo");
        type("password", "temporary test phrase");
        press("submit");
        until("returned to sign-in", () -> node("restorePreview") != null && !node("restorePreview").isVisible()
                && ((TextField) node("username")).getLength() == 0 && node("table") == null
                && label("message").startsWith("Backup restored"));
        try (var files = Files.list(temp.resolve("vault"))) {
            assertEquals(1, files.filter(file -> file.getFileName().toString().startsWith("before-restore-")).count());
        }
        type("username", "Other");
        type("password", "another test phrase");
        press("submit");
        waitForItems(1);
        fx(() -> { table().getSelectionModel().selectFirst(); return null; });
        until("view selected note", () -> node("view").isVisible() && !node("view").isDisabled());
        press("view");
        waitForNote("Restored note");
        assertTrue(fx(() -> "Demo".equals(label("note"))));
    }

    @Test void backupRestoreConfirmsAndReturnsToSignIn() throws Exception {
        Path snapshot = temp.resolve("test-backup.db");
        Path invalid = Files.writeString(temp.resolve("invalid.db"), "Invalid fixture");
        var source = new java.util.concurrent.atomic.AtomicReference<>(snapshot);
        open((window, saving) -> saving ? snapshot : source.get());
        type("username", "Demo");
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("sign in", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        signIn();
        press("addNote");
        type("title", "Field notes");
        type("note", "Fictional test memo");
        press("save");
        waitForItems(1);
        until("open note", () -> node("itemMore") != null);
        press("openBackup");
        press("createBackup");
        until("backup saved", () -> label("backupStatus").equals("Backup saved."));
        assertTrue(Files.isRegularFile(snapshot));
        assertNotNull(context.library.current().backup());
        press("closeBackup");
        until("open note again", () -> node("itemMore") != null);
        deleteItem();
        press("confirmDelete");
        waitForItems(0);
        press("openBackup");
        source.set(invalid);
        press("chooseRestore");
        until("restore rejected before confirmation", () -> label("backupStatus").startsWith("Cannot read"));
        assertFalse(fx(() -> node("restoreConfirmation").isVisible()));
        assertNotNull(context.library.current().backup());
        source.set(snapshot);
        press("chooseRestore");
        until("backup checked", () -> node("restoreConfirmation").isVisible());
        assertFalse(fx(() -> node("closeBackup").isVisible()));
        long bytes = Files.size(snapshot);
        assertTrue(fx(() -> label("restoreInfo").contains(String.format(java.util.Locale.ENGLISH, "%,d bytes", bytes))));
        key("cancelRestore", KeyCode.ESCAPE);
        assertFalse(fx(() -> node("restoreConfirmation").isVisible()));
        press("closeBackup");
        waitForItems(0);
        press("openBackup");
        press("chooseRestore");
        until("ready to restore", () -> node("restoreConfirmation").isVisible());
        snapshot("backup-restore");
        press("confirmRestore");
        until("sign in after restore", () -> node("submit") != null && node("table") == null);
        assertNull(context.library.current().backup());
        signIn();
        waitForItems(1);
        waitForNote("Field notes");
        assertEquals("Fictional test memo", fx(() -> label("note")));
    }

    private void itemOption(String label) throws Exception {
        fx(() -> {
            table().applyCss();
            table().layout();
            Node row = table().lookupAll(".table-row-cell").stream()
                    .filter(n -> n instanceof TableRow<?> r && !r.isEmpty()).findFirst().orElseThrow();
            fireItemMenu(row, label);
            return null;
        });
    }

    private void fireItemMenu(Node row, String label) {
        var bounds = row.localToScreen(row.getBoundsInLocal());
        row.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                5, 5, bounds.getMinX() + 5, bounds.getMinY() + 5, false, null));
        var menu = javafx.stage.Window.getWindows().stream()
                .filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast)
                .filter(m -> m.getOwnerWindow() == stage && m.isShowing()).findFirst().orElseThrow();
        var action = menu.getItems().stream().filter(m -> label.equals(m.getText())).findFirst().orElseThrow();
        menu.hide();
        action.fire();
    }

    private void copyKey(Node target, boolean login) {
        target.requestFocus();
        target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, login, true, false, false));
    }

    @Test void paletteAndGeneratorRespectSelectionAndDrafts() throws Exception {
        demoClipboard = new DemoClipboard();
        registerAndSignIn();
        press("openGenerator");
        fx(() -> { ((Slider) node("lengthSlider")).setValue(32); return null; });
        toggle("excludeSimilar");
        assertTrue(fx(() -> label("entropy").endsWith(" bits")));
        assertTrue(fx(() -> ((TextField) node("generatorLength")).getText().equals("32")));
        press("generate");
        until("shown by default", () -> !node("copyGenerated").isDisabled()
                && label("generated").length() == 32 && !label("generated").matches(".*[0Oo1Il•].*"));
        press("toggleGenerated");
        assertTrue(fx(() -> label("generated").equals("•".repeat(24))));
        snapshot("p1-generator");
        press("useGenerated");
        until("unsaved login", () -> node("password") instanceof PasswordField field && field.getLength() == 32);
        assertTrue(fx(() -> table().getItems().isEmpty()));
        type("title", "Dashboard sample");
        type("login", "user@example.test");
        type("password", "demo only");
        press("save");
        waitForItems(1);
        until("login under title", () -> table().lookupAll(".login-caption").stream()
                .anyMatch(n -> n instanceof Label label && label.getText().startsWith("user@example.test")));
        for (boolean login : new boolean[]{true, false}) {
            key("search", KeyCode.K, true);
            type("actionSearch", "dash");
            until("both groups", () -> ((ListView<?>) node("actionResults")).getItems().size() >= 2
                    && ((ListView<?>) node("actionResults")).getItems().getFirst().toString().equals("Dashboard sample"));
            if (login) snapshot("p1-palette");
            fx(() -> {
                var field = (TextField) node("actionSearch");
                field.requestFocus();
                if (!login) {
                    // Simulate a user selection and stop the native copy before it reaches Windows.
                    field.selectRange(0, 2);
                    field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
                        if (e.getCode() == KeyCode.C && !field.getSelectedText().isEmpty()) e.consume();
                    });
                    copyKey(field, false);
                    assertSame(field, node("actionSearch"));
                }
                field.end();
                field.deselect();
                assertTrue(field.getSelectedText().isEmpty());
                copyKey(field, login);
                return null;
            });
            until(login ? "palette login" : "palette password", () -> node("actionSearch") == null
                    && (login ? "user@example.test" : "demo only").equals(demoClipboard.value));
            waitForItems(1);
        }
        press("openPreferences");
        press("pickPEARL");
        press("customizeDashboard");
        until("layout in settings", () -> node("layoutEditor") != null);
        snapshot("p1-layout");
        press("presetFOCUS");
        press("previewLayout");
        press("cancelLayout");
        assertTrue(fx(() -> node("pickPEARL").getStyleClass().contains("chosen")));
        assertEquals(DashboardLayout.DEFAULT, context.dashboard.current());
        press("cancelPreferences");
        waitForItems(1);
        key("search", KeyCode.B, true);
        assertTrue(fx(() -> node("railLogo").isVisible() && node("railSearch").isVisible()
                && ((Button) node("manage")).getTooltip() != null));
        press("railSearch");
        assertTrue(fx(() -> stage.getScene().getFocusOwner() == node("search")));
    }

    @Test void fastActionsAndClipboardCountdown() throws Exception {
        demoClipboard = new DemoClipboard();
        registerAndSignIn();
        press("openPreferences");
        press("privacyTab");
        choose("clipboardTime", 5);
        press("savePreferences");
        waitForItems(0);
        press("add");
        type("title", "Design archive");
        type("login", "demo@example.test");
        type("password", "fixture only");
        type("website", "https://archive.example");
        press("save");
        waitForItems(1);
        until("website button", () -> node("openWebsite") != null && node("openWebsite").isVisible());
        assertNull(openedSite.get());
        press("openWebsite");
        until("browser invoked", () -> openedSite.get() != null);
        assertEquals(java.net.URI.create("https://archive.example"), openedSite.get());
        press("detailStar");
        until("favorite ready", () -> node("detailStar").getStyleClass().contains("starred"));
        fx(() -> { stage.requestFocus(); copyKey(table(), false); return null; });
        until("table password copied", () -> demoClipboard.copies == 1 && "fixture only".equals(demoClipboard.value)
                && node("clipboardCountdown").isVisible());
        assertEquals(5, context.preferences.current().clipboardSeconds());
        assertTrue(fx(() -> label("clipboardCountdown").contains("if unchanged")));
        until("table actions", () -> table().lookupAll(".copy-actions").stream().anyMatch(Node::isVisible));
        snapshot("p0-quick-copy");
        itemOption("Copy login");
        until("row login copied", () -> demoClipboard.copies == 2 && "demo@example.test".equals(demoClipboard.value));
        press("dashboard");
        until("dashboard items", () -> node("favoriteTiles") != null && node("favoriteTiles").lookup(".favorite-tile") != null);
        fx(() -> { copyKey(node("favoriteTiles").lookup(".favorite-tile"), true); return null; });
        until("favorite login copied", () -> demoClipboard.copies == 3 && "demo@example.test".equals(demoClipboard.value));
        until("favorite buttons", () -> node("favoriteTiles").lookup(".copy-actions").isVisible());
        fx(() -> { ((Button) node("favoriteTiles").lookup(".copy-password")).fire(); return null; });
        until("favorite password copied", () -> demoClipboard.copies == 4 && "fixture only".equals(demoClipboard.value));
        snapshot("p0-dashboard");
        fx(() -> { fireItemMenu(node("recentRows").lookup(".recent-row"), "Copy login"); return null; });
        until("recent login copied", () -> demoClipboard.copies == 5 && "demo@example.test".equals(demoClipboard.value));
        fx(() -> { copyKey(node("recentRows").lookup(".recent-row"), false); return null; });
        until("recent password copied", () -> demoClipboard.copies == 6 && "fixture only".equals(demoClipboard.value));
        assertFalse(fx(() -> node("overlay").isVisible()));
        until("countdown completes", () -> !node("clipboardCountdown").isManaged() && demoClipboard.value == null);
        fx(() -> { copyKey(node("recentRows").lookup(".recent-row"), true); return null; });
        until("copy before lock", () -> demoClipboard.copies == 7);
        press("logout");
        until("clipboard cleared on lock", () -> node("submit") != null && demoClipboard.value == null);
    }

    @Test void redesignedWorkspaceAndCommands() throws Exception {
        registerAndSignIn();
        press("add");
        type("title", "Observatory");
        type("login", "demo@example.test");
        type("password", "fixture only");
        press("save");
        waitForItems(1);
        until("item details", () -> node("title") instanceof Label && label("title").equals("Observatory"));
        assertEquals("O", fx(() -> label("detailBadge")));
        assertFalse(fx(() -> node("openWebsite").isManaged() || node("copyWebsite").isVisible()));
        assertNull(openedSite.get());
        itemOption("Add to favorites");
        until("starred", () -> node("detailStar") != null && node("detailStar").getStyleClass().contains("starred"));
        itemOption("Edit");
        until("edit item", () -> node("title") instanceof TextField);
        press("cancel");
        waitForItems(1);
        itemOption("Delete…");
        until("confirm delete", () -> node("cancel") != null && node("overlay").isVisible());
        press("cancel");
        waitForItems(1);
        key("sidebarGrip", KeyCode.RIGHT);
        int before = fx(() -> (int) ((javafx.scene.layout.Region) node("inspector")).getPrefWidth());
        key("detailGrip", KeyCode.LEFT);
        press("collapseSidebar");
        until("store panel choices", () -> context.workspace.current().collapsed());
        assertEquals(236, context.workspace.current().sidebar());
        assertEquals(before + 12, context.workspace.current().details());
        press("openPreferences");
        for (Theme theme : java.util.List.of(Theme.OBSIDIAN, Theme.MIDNIGHT, Theme.GRAPHITE, Theme.EMERALD, Theme.PEARL)) {
            press("pick" + theme);
            assertTrue(fx(() -> node("pick" + theme).getStyleClass().contains("chosen")));
        }
        choose("textSize", 15);
        press("workspaceTab");
        toggle("showColumns");
        press("savePreferences");
        until("theme saved", () -> node("preferencesCard") == null && context.preferences.current().theme() == Theme.PEARL);
        close();
        open();
        signIn();
        waitForItems(1);
        until("collapsed on restart", () -> !node("wordmark").isManaged() && node("detailStar") != null
                && table().getColumns().size() == 3);
        assertEquals(15, context.preferences.current().textSize());
        assertEquals(before + 12, context.workspace.current().details());
        assertTrue(fx(() -> ((Button) node("showStars")).getText().isEmpty()));
        snapshot("pearl-columns");
        key("search", KeyCode.B, true);
        until("expanded", () -> node("wordmark").isManaged());
        press("dashboard");
        until("dashboard search", () -> node("dashSearch") != null && !node("dashLogin").isDisabled());
        snapshot("pearl-dashboard");
        fx(() -> { stage.setWidth(1024); stage.setHeight(700); return null; });
        checkCompactBackupWarning("pearl-compact");
        fx(() -> { stage.setWidth(1280); stage.setHeight(800); return null; });
        type("dashSearch", "observ");
        waitForItems(1);
        assertEquals("observ", fx(() -> ((TextField) node("search")).getText()));
        key("search", KeyCode.K, true);
        type("actionSearch", "observatory");
        until("result by title", () -> !((ListView<?>) node("actionResults")).getItems().isEmpty());
        key("actionSearch", KeyCode.ENTER);
        until("opened result", () -> node("overlay").isVisible() && node("title") instanceof Label
                && label("title").equals("Observatory"));
        press("close");
        waitForItems(1);
        key("search", KeyCode.K, true);
        type("actionSearch", "category work");
        key("actionSearch", KeyCode.ENTER);
        waitForItems(0);
        assertEquals("Work", fx(() -> ((Category) ((ComboBox<?>) node("filter")).getValue()).name()));
    }

    private void registerAndSignIn() throws Exception {
        open();
        type("username", "Demo");
        type("password", "temporary test phrase");
        type("confirmation", "temporary test phrase");
        press("submit");
        until("sign in", () -> node("confirmGroup") != null && !node("confirmGroup").isVisible());
        signIn();
    }

    private void pauseWorkerDuring(Callable<Void> action) throws Exception {
        var release = new CountDownLatch(1);
        context.submit(() -> {
            try { release.await(20, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        try {
            action.call();
        } finally {
            release.countDown();
        }
        context.submit(() -> {}).get(10, TimeUnit.SECONDS);
        fx(() -> null); // Let earlier results publish on the FX thread.
    }

    @Test void sidebarCountsFollowTheShelfAcrossFilters() throws Exception {
        registerAndSignIn();
        press("addNote");
        type("title", "Sample note");
        type("note", "Fictional trip");
        category("category", new Category(1, "Personal"));
        press("save");
        waitForNote("Sample note");
        press("detailStar");
        until("favorite", () -> node("detailStar").getStyleClass().contains("starred"));
        press("add");
        type("title", "Sample account");
        type("login", "example");
        type("password", "test value");
        category("category", new Category(2, "Work"));
        press("save");
        waitForItems(2);
        press("showStars");
        waitForItems(1);
        assertEquals("Work, 0", fx(() -> sidebarCategory("Work").getAccessibleText()));
        assertEquals("Personal, 1", fx(() -> sidebarCategory("Personal").getAccessibleText()));
        fx(() -> { sidebarCategory("Work").fire(); return null; });
        waitForItems(0);
        assertEquals("Personal, 1", fx(() -> sidebarCategory("Personal").getAccessibleText()));
        press("dashboard");
        until("dashboard logins", () -> node("dashLogin") != null && !node("dashLogin").isDisabled());
        press("loginCard");
        waitForItems(1);
        assertEquals("Work, 1", fx(() -> sidebarCategory("Work").getAccessibleText()));
        assertEquals("Personal, 0", fx(() -> sidebarCategory("Personal").getAccessibleText()));
    }

    @Test void generatorInvalidatesOldAndPendingResults() throws Exception {
        registerAndSignIn();
        press("openGenerator");
        press("generate");
        until("generated", () -> !node("copyGenerated").isDisabled());
        press("length32");
        assertTrue(fx(() -> node("copyGenerated").isDisabled() && node("toggleGenerated").isDisabled()
                && label("generated").equals("No password yet")));
        pauseWorkerDuring(() -> {
            press("generate");
            toggle("digits");
            return null;
        });
        assertTrue(fx(() -> node("copyGenerated").isDisabled() && !node("generate").isDisabled()));
        press("all");
        waitForItems(0);
        press("add");
        press("generatorButton");
        press("generate");
        until("draft password", () -> !node("useGenerated").isDisabled());
        type("generatorLength", "12");
        assertTrue(fx(() -> node("useGenerated").isDisabled() && node("copyGenerated").isDisabled()));
    }

    @Test void minimizingMasksThePasswordEvenWhenMinimizeLockIsOff() throws Exception {
        registerAndSignIn();
        assertFalse(context.preferences.current().lockMinimized());
        press("openGenerator");
        press("generate");
        until("generated and visible", () -> !node("toggleGenerated").isDisabled());
        fx(() -> {
            assertTrue(((Button) node("toggleGenerated")).getText().startsWith("Hide "));
            stage.setIconified(true);
            assertTrue(label("generated").chars().allMatch(ch -> ch == '•'));
            assertEquals("Show", ((Button) node("toggleGenerated")).getText());
            assertFalse(node("copyGenerated").isDisabled());
            return null;
        });
    }

    @Test void modalMasksRevealedPasswordsAndKeepsCategoriesUsable() throws Exception {
        registerAndSignIn();
        press("openGenerator");
        press("generate");
        until("generated", () -> !node("copyGenerated").isDisabled());
        assertTrue(fx(() -> ((Button) node("toggleGenerated")).getText().startsWith("Hide ")));
        press("openBackup");
        assertTrue(fx(() -> label("generated").chars().allMatch(ch -> ch == '•')));
        press("closeBackup");
        assertEquals("Show", fx(() -> ((Button) node("toggleGenerated")).getText()));
        pauseWorkerDuring(() -> {
            press("manage");
            press("openBackup");
            press("closeBackup");
            return null;
        });
        assertTrue(fx(() -> !node("categoryTable").isDisabled() && !node("newCategory").isDisabled()));
    }

    @Test void pendingFindingCannotReplaceTheBackupDialog() throws Exception {
        registerAndSignIn();
        press("add");
        type("title", "Field account");
        type("login", "test owner");
        type("password", "password123");
        press("save");
        waitForItems(1);
        press("securityCenter");
        waitForAudit("1", "0");
        pauseWorkerDuring(() -> {
            fx(() -> {
                ((TableView<?>) node("findings")).getSelectionModel().selectFirst();
                return null;
            });
            key("findings", KeyCode.ENTER);
            press("openBackup");
            return null;
        });
        assertTrue(fx(() -> node("closeBackup") != null && node("reveal") == null));
        press("closeBackup");
        openFirstFinding();
        press("close");
    }

    @Test void passwordToolsPreserveDraftsAndRefreshFindings() throws Exception {
        registerAndSignIn();
        for (int i = 1; i <= 2; i++) {
            press("add");
            type("title", "Field account " + i);
            type("website", "https://field.example");
            type("login", "test owner");
            type("password", "password123");
            type("note", "Fictional login note");
            press("save");
            waitForItems(i);
        }
        press("addNote");
        type("title", "Field notes");
        type("note", "Fictional trip schedule");
        press("save");
        waitForItems(3);
        press("openGenerator");
        type("generatorLength", "7");
        press("generate");
        assertTrue(fx(() -> label("generatorStatus").contains("8 to 64")));
        type("generatorLength", "20");
        key("generate", KeyCode.ENTER);
        until("generator result", () -> !node("copyGenerated").isDisabled());
        assertTrue(fx(() -> ((Button) node("toggleGenerated")).getText().startsWith("Hide ")));
        press("toggleGenerated");
        assertTrue(fx(() -> label("generated").equals("•".repeat(20))));
        assertTrue(fx(() -> node("useGenerated").isVisible()));
        snapshot("generator");
        press("securityCenter");
        waitForAudit("2", "2");
        assertEquals("2", fx(() -> label("attention")));
        assertEquals("1 reuse group", fx(() -> label("groupCount")));
        snapshot("security-center");
        fx(() -> { ((ToggleButton) node("onlyReused")).fire(); return null; });
        assertEquals(2, fx(() -> ((TableView<?>) node("findings")).getItems().size()));
        fx(() -> { ((ToggleButton) node("allFindings")).fire(); return null; });

        fx(() -> {
            stage.setWidth(1024);
            stage.setHeight(700);
            return null;
        });
        until("minimum window", () -> stage.getWidth() <= 1024.0);
        openFirstFinding();
        press("edit");
        press("generatorButton");
        press("generate");
        until("draft generator result", () -> !node("useGenerated").isDisabled());
        press("toggleGenerated");
        snapshot("generator-dialog");
        key("generatorLength", KeyCode.ESCAPE);
        assertTrue(fx(() -> ((PasswordField) node("password")).getText().equals("password123")));
        press("generatorButton");
        press("generate");
        until("usable password", () -> !node("useGenerated").isDisabled());
        key("useGenerated", KeyCode.ENTER);
        assertTrue(fx(() -> ((PasswordField) node("password")).getLength() == 20));
        key("password", KeyCode.ESCAPE);
        waitForAudit("2", "2");
        openFirstFinding();
        press("reveal");
        assertTrue(fx(() -> label("password").equals("password123")));
        press("edit");
        press("generatorButton");
        press("generate");
        until("usable password", () -> !node("useGenerated").isDisabled());
        press("useGenerated");
        press("save");
        waitForAudit("2", "0");
        assertEquals("1", fx(() -> label("attention")));
        fx(() -> { ((ToggleButton) node("onlyReused")).fire(); return null; });
        assertEquals(0, fx(() -> ((TableView<?>) node("findings")).getItems().size()));
        fx(() -> { ((ToggleButton) node("onlyWeak")).fire(); return null; });
        until("weak row with edit shortcut", () -> node("findings").lookupAll(".button").stream()
                .anyMatch(n -> n instanceof Button b && b.getText().equals("Change password") && b.isVisible()));
        snapshot("p1-security");
        assertTrue(fx(() -> node("findings").lookupAll(".finding-reasons").stream()
                .anyMatch(n -> n instanceof Label reason && reason.isVisible() && !reason.getText().isBlank()
                        && !reason.isTextTruncated() && reason.getParent().getBoundsInLocal().getHeight()
                        >= reason.prefHeight(reason.getWidth()))), "The finding must fit its row");
        fx(() -> {
            node("findings").lookupAll(".button").stream().filter(n -> n instanceof Button b
                    && b.getText().equals("Change password") && b.isVisible()).map(Button.class::cast)
                    .findFirst().orElseThrow().fire();
            return null;
        });
        until("password edit focused", () -> node("password") instanceof PasswordField
                && activeWindow().getScene().getFocusOwner() == node("password"));
        press("cancel");
        openFirstFinding();
        assertEquals("Field account 2", fx(() -> label("title")));
        if (Boolean.getBoolean("test.systemClipboard")) {
            checkSystemClipboard();
        } else {
            press("close");
            press("logout");
        }
        until("sign in again", () -> node("submit") != null);
        signIn();
        waitForItems(3);
        press("securityCenter");
        waitForAudit("2", "0");
        assertEquals("1", fx(() -> label("attention")));
        press("all");
        waitForItems(3);
        fx(() -> {
            table().getSelectionModel().select(table().getItems().stream()
                    .filter(item -> item.title().equals("Field account 1")).findFirst().orElseThrow());
            return null;
        });
        press("view");
        until("updated login details", () -> node("copySaved") != null);
        assertEquals("test owner", fx(() -> label("login")));
        assertEquals("https://field.example", fx(() -> label("website")));
        assertEquals("Fictional login note", fx(() -> label("note")));
    }

    private void waitForAudit(String checked, String reused) throws Exception {
        until("security report", () -> node("checked") != null
                && checked.equals(label("checked")) && reused.equals(label("reused")));
    }

    private void openFirstFinding() throws Exception {
        fx(() -> {
            ((TableView<?>) node("findings")).getSelectionModel().selectFirst();
            return null;
        });
        key("findings", KeyCode.ENTER);
        until("finding details", () -> node("copySaved") != null);
    }

    private void checkSystemClipboard() throws Exception {
        ClipboardContent previous = fx(() -> {
            var board = Clipboard.getSystemClipboard();
            var snapshot = new ClipboardContent();
            for (var format : board.getContentTypes()) {
                Object value = board.getContent(format);
                assertNotNull(value, "Current clipboard format cannot be preserved. Retry with an empty clipboard.");
                snapshot.put(format, value);
            }
            return snapshot;
        });
        String replacement = "External clipboard test text";
        try {
            press("copySaved");
            assertTrue(fx(() -> label("copyStatus").startsWith("Copied.") &&
                    "password123".equals(Clipboard.getSystemClipboard().getString())));
            fx(() -> { setClipboard(replacement); return null; });
            TimeUnit.SECONDS.sleep(21);
            assertTrue(fx(() -> replacement.equals(Clipboard.getSystemClipboard().getString())));
            press("copySaved");
            press("close");
            press("logout");
            assertTrue(fx(() -> !Clipboard.getSystemClipboard().hasString()));
        } finally {
            fx(() -> {
                var board = Clipboard.getSystemClipboard();
                if (!board.hasString() || replacement.equals(board.getString())
                        || "password123".equals(board.getString())) {
                    if (previous.isEmpty()) board.clear();
                    else assertTrue(board.setContent(previous));
                }
                return null;
            });
        }
    }

    private static void setClipboard(String text) {
        var board = Clipboard.getSystemClipboard();
        if (text == null) board.clear();
        else {
            var content = new ClipboardContent();
            content.putString(text);
            assertTrue(board.setContent(content));
        }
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
