package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import javafx.util.Duration;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.model.Preferences.*;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.LibraryStore;

final class VaultController {
    @FXML private StackPane shell, overlay, inspector, pages;
    @FXML private BorderPane workspace;
    @FXML private StackPane masthead;
    @FXML private Button openPreferences, quickTour, clearSearch;
    @FXML private Label greeting, searchHint, lockStatus;
    @FXML private ComboBox<Sort> sortOrder;
    private SessionLock lock;
    private Stage setupWindow;
    private Landscape banner;
    private Preferences visual;
    @FXML private Label counter, avatar, owner, emptyTitle, emptyText, status, pageTitle;
    @FXML private Button add, addNote, emptyAction, view, all, notes, manage;
    @FXML private Button openGenerator, securityCenter, openBackup, dashboard, showStars;
    @FXML private Label toast;
    private final PauseTransition toastTimeout = new PauseTransition(Duration.seconds(2.3));
    private DashboardController home;
    private boolean changingStar;
    private enum Shelf { ALL, NOTES, LOGINS, FAVORITES }
    private Shelf shelf = Shelf.ALL;
    @FXML private SVGPath emptyIcon;
    @FXML private javafx.scene.shape.Arc lockArc;
    @FXML private javafx.scene.shape.Rectangle selectionRail;
    private javafx.animation.TranslateTransition railSlide;
    private Button railTarget;
    @FXML private ComboBox<Category> filter;
    @FXML private TextField search;
    @FXML private VBox categories, itemsPage;
    @FXML private TableView<Item> table;
    @FXML private TableColumn<Item, Item> nameColumn;
    @FXML private TableColumn<Item, Category> categoryColumn;
    @FXML private TableColumn<Item, Item> dateColumn;

    private final AppContext context;
    private final Navigator navigator;
    private final Session session;
    private final Tasks tasks;
    private final PasswordClipboard clipboard = PasswordClipboard.system();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(180));
    private Runnable cancelList = () -> {}, cancelRead = () -> {};
    private List<Category> choices = List.of();
    private Listing sidebarData;
    private Category sidebarChoice;
    private DetailsController details;
    private EditorController editor;
    private CategoriesController categoryPage;
    private GeneratorController generatorPage, editorGenerator;
    private SecurityCenterController auditPage;
    private BackupController backupDialog;
    private TourController tour;
    private Node editorPane;
    private UUID editingId;
    private boolean updating, narrow, emptyVault, writing;

    VaultController(AppContext context, Navigator navigator, Session session) {
        this.context = context;
        this.navigator = navigator;
        this.session = session;
        tasks = new Tasks(context, () -> context.auth.isCurrent(session));
    }

    @FXML private void initialize() {
        visual = preferences();
        banner = new Landscape(Landscape.Size.BANNER, visual.theme(), visual.rounded());
        masthead.getChildren().addFirst(banner);
        lock = new SessionLock(context.clock, shell, navigator.minimized(), visual, this::lockNow);
        lock.onCountdown(seconds -> {
            lockStatus.setText(seconds == 0 ? "Local vault" : "Lock in " + seconds + "s");
            lockArc.setLength(-12.0 * seconds);
            lockArc.setVisible(seconds > 0);
        });
        shell.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        Appearance.options(sortOrder, Sort.values(), "");
        sortOrder.setValue(visual.sort());
        sortOrder.setOnAction(e -> {
            if (!updating && !overlay.isVisible()) refresh(selectedId());
        });
        toolIcon(dashboard, "M0 1 H6 V10 H0 Z M10 1 H16 V6 H10 Z M0 14 H6 V16 H0 Z M10 10 H16 V16 H10 Z");
        showStars.setGraphic(Glyph.STAR.icon());
        toastTimeout.setOnFinished(_ -> visible(toast, false));
        toolIcon(openGenerator, "M2 15 L12 5 L15 8 L5 18 Z M9 8 L12 11 M3 2 V6 M1 4 H5 M15 1 V3 M14 2 H16 M16 13 V17 M14 15 H18");
        toolIcon(securityCenter, "M1 3 L9 0 L17 3 V9 Q16 15 9 19 Q2 15 1 9 Z M5 9 L8 12 L13 6");
        toolIcon(openBackup, "M1 9 A8 8 0 1 1 3 14 M1 4 V9 H6 M9 5 V10 L12 12");
        toolIcon(openPreferences, "M1 4 H5 M10 4 H18 M1 14 H10 M15 14 H18 M5 4 A2.5 2.5 0 1 1 10 4 A2.5 2.5 0 1 1 5 4 M10 14 A2.5 2.5 0 1 1 15 14 A2.5 2.5 0 1 1 10 14");
        toolIcon(quickTour, "M1 10 A8 8 0 1 1 17 10 A8 8 0 1 1 1 10 M6 7 Q6 4 9 4 Q15 5 9 10 V11 M9 14 V15");
        searchHint.visibleProperty().bind(search.textProperty().isEmpty().and(search.widthProperty().greaterThan(292)));
        clearSearch.visibleProperty().bind(search.textProperty().isNotEmpty());
        clearSearch.managedProperty().bind(clearSearch.visibleProperty());
        searchHint.managedProperty().bind(searchHint.visibleProperty());
        add.setTooltip(new Tooltip("New item  ·  Ctrl+N"));
        addNote.setTooltip(new Tooltip("New note  ·  Ctrl+Shift+N"));
        openPreferences.setTooltip(new Tooltip("Settings  ·  Ctrl+,"));
        add.setDisable(true);
        addNote.setDisable(true);
        navigation(new Listing(List.of(), List.of(), false), Category.ALL);
        filter.setValue(Category.ALL);
        ItemCells.configure(this, table, nameColumn, categoryColumn, dateColumn);
        view.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        table.getSelectionModel().selectedItemProperty().addListener((_, _, item) -> {
            if (!updating) select(item);
        });
        table.setOnKeyPressed(e -> {
            if (narrow && e.getCode() == KeyCode.ENTER) view();
        });
        table.setRowFactory(t -> {
            TableRow<Item> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (narrow && !row.isEmpty() && e.getClickCount() == 2) view();
            });
            return row;
        });
        debounce.setOnFinished(e -> refresh(null));
        search.textProperty().addListener((_, _, value) -> {
            if (!updating) {
                cancelList.run();
                debounce.playFromStart();
            }
        });
        filter.valueProperty().addListener((_, _, value) -> {
            if (!updating && value != null) refresh(null);
        });
        shell.heightProperty().addListener((_, _, h) -> shell.pseudoClassStateChanged(
                javafx.css.PseudoClass.getPseudoClass("short"), h.doubleValue() < 730));
        shell.widthProperty().addListener((_, _, width) -> resize(width.doubleValue()));
        applyPreferences(visual, visual.sort());
        // Wait for the initial settings before listing or decrypting any items.
        if (!context.preferences.configured()) workspace.setVisible(false);
        else openStartPage();
    }

    private static void toolIcon(Button button, String path) {
        var shape = new SVGPath();
        shape.setContent(path);
        shape.getStyleClass().add("icon");
        var box = new StackPane(shape);
        box.setMinWidth(18);
        button.setGraphic(box);
    }

    Preferences preferences() { return context.preferences.current(); }

    private UUID selectedId() { return selected() == null ? null : selected().id(); }

    private void animatePage(Node page) {
        hideToast();
        Appearance.enter(page, preferences().motion(), 0, 9);
    }

    private void openStartPage() {
        switch (preferences().home()) {
            case DASHBOARD -> dashboard();
            case FAVORITES -> favorites();
            case SECURE_NOTES -> notes();
            case ALL_ITEMS -> all();
        }
    }

    private static Listing sorted(Listing data, Sort sort, Shelf shelf, LibraryStore.State library) {
        Comparator<Item> order = switch (sort) {
            case TITLE -> Comparator.comparing(Item::title, String.CASE_INSENSITIVE_ORDER);
            case REVERSE_TITLE -> Comparator.comparing(Item::title, String.CASE_INSENSITIVE_ORDER).reversed();
            case UPDATED -> library.byUpdate();
            case CREATED -> Comparator.comparing(Item::created).reversed();
            case CATEGORY -> Comparator.comparing(item -> item.category().name(), String.CASE_INSENSITIVE_ORDER);
        };
        return new Listing(data.items().stream().filter(item -> switch (shelf) {
            case FAVORITES -> library.stars().contains(item.id());
            case LOGINS -> item.type() == EntryType.LOGIN;
            default -> true;
        }).sorted(order).toList(), data.groups(), data.notesOnly());
    }

    void welcome() {
        if (!context.preferences.configured()) settings(true);
        else if (context.needsTour()) quickTour();
    }

    @FXML private void actions() {
        if (writing || overlay.isVisible() || (categoryPage != null && categoryPage.isLoading())) return;
        var commands = new ArrayList<ActionsController.Action>();
        commands.add(action("Search items", "Ctrl+F", () -> {
            if (!itemsPage.isVisible()) all();
            search.requestFocus();
            search.selectAll();
        }));
        commands.add(action("Dashboard", "", this::dashboard));
        commands.add(action("Favorites", "", this::favorites));
        if (home != null && home.ready()) {
            commands.add(action("Customize dashboard", "", this::customizeDashboard));
            commands.add(action("New login", "Ctrl+N", () -> newDashboardItem(false)));
            commands.add(action("New note", "Ctrl+Shift+N", () -> newDashboardItem(true)));
        } else if (itemsPage.isVisible() && !add.isDisabled()) {
            commands.add(action(shelf == Shelf.NOTES ? "New note" : "New login", "Ctrl+N", this::add));
            if (shelf != Shelf.NOTES) commands.add(action("New note", "Ctrl+Shift+N", this::addNote));
        }
        commands.add(action("All items", "", this::all));
        commands.add(action("Secure Notes", "", this::notes));
        commands.add(action("Categories", "", this::manage));
        commands.add(action("New category", "", this::addCategory));
        commands.add(action("Password Generator", "", this::generator));
        commands.add(action("Security Center", "", this::securityCenter));
        commands.add(action("Backup & Restore", "", this::backup));
        commands.add(action("Settings", "Ctrl+,", this::settings));
        commands.add(action("Quick tour", "", this::quickTour));
        commands.add(action("Lock vault", "Ctrl+L", lock::request));
        var controller = new ActionsController(commands, this::dismiss);
        try {
            clearDetails();
            modal(Navigator.load("actions", controller));
            controller.focus();
        } catch (IOException e) {
            showError("Could not open quick actions.");
        }
    }

    private ActionsController.Action action(String title, String shortcut, Runnable open) {
        return new ActionsController.Action(title, shortcut, () -> {
            dismiss();
            open.run();
        });
    }

    private void openGuide(PreferencesController controller) {
        overlay.getChildren().remove(controller.card());
        setupWindow = navigator.setupWindow(controller);
        var content = setupWindow.getScene();
        lock.watch(controller.card());
        content.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        setupWindow.show();
        controller.focus();
    }

    @FXML private void settings() { settings(false); }

    private void settings(boolean setup) {
        if (writing || overlay.isVisible() || (categoryPage != null && categoryPage.isLoading())) return;
        var controller = new PreferencesController(context.preferences, tasks, this::preview, this::openGuide, saved -> {
            clearModal();
            workspace.setVisible(true);
            applyPreferences(preferences(), saved ? preferences().sort() : sortOrder.getValue());
            if (saved && generatorPage != null) generatorPage.apply(preferences());
            if (setup) {
                openStartPage();
                if (context.needsTour()) quickTour();
            } else if (categoryPage != null) refreshCategories(filter.getValue());
            else if (!toolsOpen()) refresh(selectedId());
            if (!overlay.isVisible() && !setup) openPreferences.requestFocus();
        });
        try {
            var panel = Navigator.load("preferences", controller);
            clearDetails();
            modal(panel);
            if (setup) controller.guide();
            else controller.focus();
        } catch (IOException e) {
            if (setup) {
                workspace.setVisible(true);
                refresh(null);
            }
            showError("Could not open settings.");
        }
    }

    private void applyPreferences(Preferences p, Sort order) {
        preview(p);
        lock.apply(p);
        clipboard.setTimeout(p.clipboardSeconds());
        updating = true;
        sortOrder.setValue(order);
        updating = false;
        resize(shell.getWidth());
    }

    private void preview(Preferences p) {
        visual = p;
        Appearance.apply(shell, p);
        banner.setTheme(p.theme(), p.rounded());
        banner.live(p);
        visible(banner, p.landscape());
        masthead.getStyleClass().remove("scenic");
        if (p.landscape()) masthead.getStyleClass().add("scenic");
        String name = session.username();
        owner.setText(p.hideOwner() ? "Private" : name);
        avatar.setText(PreferencesController.avatarText(p.avatar(), p.hideOwner() ? "◆" : ItemCells.initial(name)));
        int hour = LocalTime.now(context.clock).getHour();
        String hello = hour < 6 ? "Welcome back" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
        greeting.setGraphic((hour >= 6 && hour < 18 ? Glyph.SUN : Glyph.MOON).icon());
        greeting.setText(p.hideOwner() ? "Personal vault" : hello + ", " + name);
        if (home != null) home.preview(p);
        table.setFixedCellSize(Appearance.rowHeight(p));
        ItemCells.websites(this, nameColumn, p.showWebsites());
        shell.lookupAll(".nav-count").forEach(node -> visible(node, p.showCounts()));
    }

    @FXML private void clearSearch() {
        search.clear();
        search.requestFocus();
    }

    private boolean lockNow() {
        if (backupDialog != null && backupDialog.busy()) return false;
        if (context.auth.isCurrent(session)) logout();
        return true;
    }

    private void shortcut(KeyEvent event) {
        if (!event.isShortcutDown() || event.isAltDown() || !context.auth.isCurrent(session)) return;
        if (event.getCode() == KeyCode.L) {
            event.consume();
            lock.request();
            return;
        }
        if (writing || overlay.isVisible()) return;
        switch (event.getCode()) {
            case K -> actions();
            case COMMA -> settings();
            case F -> {
                if (!itemsPage.isVisible()) showItems(false, Category.ALL);
                search.requestFocus();
                search.selectAll();
            }
            case N -> {
                if (home != null) newDashboardItem(event.isShiftDown());
                else if (!itemsPage.isVisible() || add.isDisabled()) return;
                else if (event.isShiftDown()) addNote();
                else add();
            }
            default -> { return; }
        }
        event.consume();
    }

    private void resize(double width) {
        boolean compact = width < 1140 || !preferences().preview();
        if (narrow == compact && width != 0) return;
        narrow = compact;
        visible(view, narrow);
        if (overlay.isVisible() && details != null && auditPage == null && home == null) dismiss();
        if (!overlay.isVisible() && categoryPage == null && !toolsOpen()) select(selected());
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    private Item selected() { return table.getSelectionModel().getSelectedItem(); }

    @FXML void all() { showItems(false, Category.ALL); }
    @FXML void notes() { showItems(true, Category.ALL); }

    @FXML private void toggleStars() {
        if (shelf == Shelf.FAVORITES) all();
        else favorites();
    }

    void logins() { showShelf(Shelf.LOGINS, Category.ALL); }
    void favorites() { showShelf(Shelf.FAVORITES, Category.ALL); }
    void recent() {
        updating = true;
        sortOrder.setValue(Sort.UPDATED);
        updating = false;
        all();
    }

    void showItems(boolean onlyNotes, Category choice) {
        showShelf(onlyNotes ? Shelf.NOTES : Shelf.ALL, choice);
    }

    private void showShelf(Shelf next, Category choice) {
        if (writing) return;
        cancelList.run();
        leaveCategories();
        leaveTools();
        shelf = next;
        boolean notesOnly = shelf == Shelf.NOTES;
        showStars.getStyleClass().remove("starred");
        if (shelf == Shelf.FAVORITES) showStars.getStyleClass().add("starred");
        showStars.setAccessibleText(shelf == Shelf.FAVORITES ? "Show all items" : "Show favorites");
        showStars.getTooltip().setText(showStars.getAccessibleText());
        animatePage(itemsPage);
        pageTitle.setText(switch (next) {
            case ALL -> "All items";
            case NOTES -> "Secure Notes";
            case LOGINS -> "Logins";
            case FAVORITES -> "Favorites";
        });
        add.setText(notesOnly ? "New note" : "New login");
        visible(addNote, !notesOnly);
        String prompt = notesOnly ? "Search notes by title" : "Search by title or website";
        search.setPromptText(prompt);
        search.setAccessibleText(prompt);
        updating = true;
        table.getItems().clear();
        search.clear();
        filter.setValue(choice);
        updating = false;
        refresh(null);
        (notesOnly ? notes : all).requestFocus();
    }

    @FXML void manage() { openCategories(filter.getValue(), ignored -> {}); }

    @FXML void addCategory() { openCategories(filter.getValue(), CategoriesController::create); }

    private void openCategories(Category preferred, Consumer<CategoriesController> afterLoad) {
        if (writing) return;
        leaveTools();
        if (categoryPage == null) {
            var controller = new CategoriesController(this, context.vault, session, tasks);
            try {
                var page = Navigator.load("categories", controller);
                debounce.stop();
                cancelList.run();
                clearDetails();
                updating = true;
                table.getItems().clear();
                updating = false;
                categoryPage = controller;
                // Keep the TableView in its scene so JavaFX preserves column sizing.
                itemsPage.setVisible(false);
                pages.getChildren().add(page);
                animatePage(page);
            } catch (IOException e) {
                showError("Could not open categories.");
                return;
            }
        }
        refreshCategories(preferred, afterLoad);
    }

    void refreshCategories(Category preferred) {
        refreshCategories(preferred, ignored -> {});
    }

    private void refreshCategories(Category preferred, Consumer<CategoriesController> afterLoad) {
        cancelList.run();
        categoryPage.loading();
        cancelList = tasks.run(() -> context.vault.categories(session), groups -> {
            var data = new Listing(List.of(), groups, false);
            Category current = filter.getValue();
            Category choice = groups.stream().map(CategorySummary::category)
                    .filter(c -> Objects.equals(c.id(), current.id())).findFirst().orElse(Category.ALL);
            updating = true;
            updateChoices(data, choice);
            updating = false;
            navigation(data, Category.ALL);
            categoryPage.populate(groups, preferred);
            afterLoad.accept(categoryPage);
        }, error -> categoryPage.failed());
    }

    private void leaveCategories() {
        if (categoryPage == null) return;
        categoryPage.clear();
        categoryPage = null;
        pages.getChildren().removeLast();
        itemsPage.setVisible(true);
    }

    void back() {
        leaveCategories();
        refresh(null);
        search.requestFocus();
    }

    private Tasks screenTasks() {
        return new Tasks(context, () -> context.auth.isCurrent(session));
    }

    private boolean toolsOpen() { return generatorPage != null || auditPage != null || home != null; }

    private void showTool(Node page, Button nav) {
        leaveCategories();
        leaveTools();
        debounce.stop();
        cancelList.run();
        clearDetails();
        for (Button button : List.of(all, notes, manage, dashboard)) button.getStyleClass().remove("active");
        nav.getStyleClass().add("active");
        highlightNav(nav);
        itemsPage.setVisible(false);
        pages.getChildren().add(page);
        animatePage(page);
        page.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                leaveTools();
                refresh(null);
                search.requestFocus();
            } else {
                activateFocusedButton(event);
            }
        });
    }

    private void leaveTools() {
        if (!toolsOpen()) return;
        clearDetails();
        if (home != null) home.close();
        home = null;
        dashboard.getStyleClass().remove("active");
        if (generatorPage != null) generatorPage.close();
        if (auditPage != null) auditPage.close();
        generatorPage = null;
        auditPage = null;
        openGenerator.getStyleClass().remove("active");
        securityCenter.getStyleClass().remove("active");
        pages.getChildren().removeLast();
        itemsPage.setVisible(true);
    }

    @FXML private void dashboard() {
        if (home != null) {
            home.refresh();
            return;
        }
        var controller = new DashboardController(this, context.vault, screenTasks(), session, context.clock);
        try {
            var page = Navigator.load("dashboard", controller);
            showTool(page, dashboard);
            home = controller;
            dashboard.requestFocus();
            controller.refresh();
        } catch (IOException e) {
            showError("Could not open Dashboard.");
        }
    }

    DashboardLayout dashboardLayout() { return context.dashboard.current(); }

    void lockVault() { lock.request(); }

    void customizeDashboard() {
        if (home == null || writing || overlay.isVisible()) return;
        var controller = new DashboardEditorController(dashboardLayout(), this::saveDashboard, () -> {
            dismiss();
            home.focusCustomize();
        });
        try {
            modal(Navigator.load("dashboard-editor", controller));
            controller.focus();
        } catch (IOException e) {
            home.error("Could not open dashboard settings.");
        }
    }

    private void saveDashboard(DashboardLayout value, Runnable failed) {
        tasks.run(() -> {
            if (!context.auth.isCurrent(session)) throw new IllegalStateException();
            context.dashboard.save(value);
            return value;
        }, saved -> {
            clearModal();
            home.applyLayout(saved);
            home.focusCustomize();
            notifyUser("Dashboard saved", true);
        }, _ -> failed.run());
    }

    String greeting() { return greeting.getText(); }
    LibraryStore library() { return context.library; }
    CategoryStyle style(Category category) { return library().current().style(category); }

    int nextCategoryId() {
        return choices.stream().map(Category::id).filter(Objects::nonNull).max(Integer::compare).orElse(0) + 1;
    }

    void dashboardLoaded(Listing data) {
        choices = List.copyOf(data.counts().keySet());
        navigation(data, Category.ALL);
    }

    void newDashboardItem(boolean note) {
        if (home != null && home.ready()) openEditor(null, null, note ? EntryType.NOTE : EntryType.LOGIN);
    }

    void openDashboardItem(Item item) {
        if (overlay.isVisible() || home == null || !home.ready()) return;
        cancelRead.run();
        cancelRead = tasks.run(() -> context.vault.read(session, item.id()), data -> {
            if (home != null && !overlay.isVisible()) displayDetails(item.id(), data, true);
        }, _ -> home.error("Could not open this item. Try refreshing Dashboard."));
    }

    boolean favorite(UUID id) { return library().current().stars().contains(id); }

    void toggleFavorite(UUID id) {
        if (changingStar || writing) return;
        changingStar = true;
        boolean selected = !favorite(id);
        tasks.run(() -> {
            if (!context.auth.isCurrent(session)) throw new IllegalStateException();
            library().favorite(id, selected);
            return selected;
        }, starred -> {
            changingStar = false;
            table.refresh();
            if (details != null) details.updateStar();
            if (home != null) home.render(visual);
            if (itemsPage.isVisible() && shelf == Shelf.FAVORITES && !overlay.isVisible()) refresh(null);
            notifyUser(starred ? "Added to favorites" : "Removed from favorites", true);
        }, _ -> {
            changingStar = false;
            notifyUser("Could not save favorites on this device.", false);
        });
    }

    private void hideToast() {
        toastTimeout.stop();
        visible(toast, false);
    }

    private void notifyUser(String message, boolean success) {
        toast.setText(message);
        toast.setGraphic((success ? Glyph.CHECK : Glyph.ALERT).icon());
        StackPane.setMargin(toast, new javafx.geometry.Insets(0, 0, 22, 0));
        visible(toast, true);
        Appearance.enter(toast, visual.motion(), 0, 8);
        toastTimeout.playFromStart();
    }

    @FXML void generator() {
        if (generatorPage != null) return;
        var controller = new GeneratorController(screenTasks(), clipboard, preferences(), null, () -> {});
        try {
            var panel = Navigator.load("generator", controller);
            var page = new StackPane(panel);
            page.getStyleClass().add("content-area");
            page.setAlignment(Pos.CENTER);
            showTool(page, openGenerator);
            generatorPage = controller;
            Platform.runLater(() -> {
                if (generatorPage == controller) controller.focus();
            });
        } catch (IOException e) {
            controller.close();
            showError("Could not open the generator.");
        }
    }

    @FXML void securityCenter() {
        if (auditPage != null) {
            auditPage.refresh();
            return;
        }
        var controller = new SecurityCenterController(screenTasks(), session, context.vault, this::openFinding);
        try {
            showTool(Navigator.load("security-center", controller), securityCenter);
            auditPage = controller;
            controller.focus();
            controller.refresh();
        } catch (IOException e) {
            controller.close();
            showError("Could not open Security Center.");
        }
    }

    @FXML void backup() {
        if (overlay.isVisible()) return;
        // This task scope must deliver the result after a successful restore invalidates the session.
        var controller = new BackupController(new Tasks(context, () -> true), context.backup, session,
                navigator.backupPicker(), this::closeBackupDialog, navigator::restored, navigator::recoveryRequired);
        try {
            Node panel = Navigator.load("backup", controller);
            backupDialog = controller;
            modal(panel);
            controller.focus();
        } catch (IOException e) {
            controller.close();
            showError("Could not open Backup & Restore.");
        }
    }

    private void closeBackupDialog() {
        clearModal();
        if (home != null) home.refresh();
        else if (!toolsOpen() && categoryPage == null) refresh(null);
        openBackup.requestFocus();
    }

    private void openFinding(SecurityReport.Finding finding) {
        if (auditPage == null || overlay.isVisible()) return;
        cancelRead.run();
        cancelRead = tasks.run(() -> {
            var groups = context.vault.categories(session);
            var data = context.vault.read(session, finding.id());
            return new FindingDetails(groups.stream().map(CategorySummary::category).toList(), data);
        }, found -> {
            choices = found.categories();
            displayDetails(finding.id(), found.data(), true);
        }, e -> auditPage.openFailed());
    }

    private record FindingDetails(List<Category> categories, EntryData data) {}

    String copyPassword(String password) { return clipboard.copy(password); }

    void generateFor(EditorController source) {
        if (editor != source || editorGenerator != null || writing) return;
        var controller = new GeneratorController(screenTasks(), clipboard, preferences(), source::usePassword, this::returnToEditor);
        try {
            Node panel = Navigator.load("generator", controller);
            editorGenerator = controller;
            modal(panel);
            controller.focus();
        } catch (IOException e) {
            controller.close();
            source.failed(e);
        }
    }

    private void returnToEditor() {
        editorGenerator.close();
        editorGenerator = null;
        overlay.getChildren().setAll(editorPane);
        editor.focusGenerator();
    }

    private void reset(UUID preferred) {
        updating = true;
        search.clear();
        filter.setValue(Category.ALL);
        updating = false;
        refresh(preferred);
    }

    private void refresh(UUID preferred) {
        debounce.stop();
        cancelList.run();
        clearDetails();
        String query = search.getText();
        Category choice = filter.getValue();
        showError("");
        table.setDisable(true);
        Shelf scope = shelf;
        Sort sort = sortOrder.getValue();
        cancelList = tasks.run(() -> sorted(context.vault.list(session, query, choice, scope == Shelf.NOTES), sort, scope, library().current()),
                data -> populate(data, choice, preferred), e -> {
                    table.setDisable(false);
                    updating = true;
                    table.getItems().clear();
                    updating = false;
                    counter.setText("Unavailable");
                    visible(inspector, false);
                    emptyTitle.setText("Cannot load items");
                    emptyText.setText("");
                    emptyAction.setVisible(false);
                    showError(query.length() > 2048 ? "Search is limited to 2,048 characters."
                            : "Could not load the list. Select All items to retry.");
                });
    }

    private void populate(Listing data, Category choice, UUID preferred) {
        // A just-deleted category may still be selected if navigation interrupted the reload.
        if (!Category.ALL.equals(choice)) {
            Integer requestedId = choice.id();
            Category current = data.groups().stream().map(CategorySummary::category)
                    .filter(c -> Objects.equals(requestedId, c.id())).findFirst().orElse(null);
            if (current == null) {
                filter.setValue(Category.ALL);
                return;
            }
            choice = current;
        }
        updating = true;
        table.setDisable(false);
        add.setDisable(false);
        addNote.setDisable(false);
        boolean notesOnly = shelf == Shelf.NOTES;
        emptyVault = data.total() == 0;
        String unit = notesOnly ? " note" : " item";
        counter.setText(data.items().size() == data.total() ? data.total() + unit + (data.total() == 1 ? "" : "s")
                : data.items().size() + " of " + data.total());
        if (shelf == Shelf.FAVORITES || shelf == Shelf.LOGINS) {
            counter.setText(data.items().size() + (data.items().size() == 1 ? " item" : " items"));
        }
        updateChoices(data, choice);
        navigation(data, choice);
        emptyIcon.setContent(!emptyVault ? "M19 19 L27 27 M22 11 A11 11 0 1 1 0 11 A11 11 0 1 1 22 11"
                : notesOnly ? "M2 1 H18 L26 9 V29 H2 Z M17 1 V10 H26 M8 16 H20 M8 22 H16"
                : "M2 9 H26 V28 H2 Z M7 9 V6 A7 7 0 0 1 21 6 V9 M14 16 V21");
        emptyTitle.setText(emptyVault ? (notesOnly ? "Create your first note" : "Create your first item")
                : (notesOnly ? "No matching notes" : "No matching items"));
        emptyText.setText(emptyVault ? (notesOnly ? "Keep private text in an encrypted note." : "Save a login or a secure note.")
                : "Try another search or category.");
        emptyAction.setText(emptyVault ? add.getText() : "Clear filters");
        emptyAction.setGraphic((emptyVault ? (notesOnly ? Glyph.PAPER : Glyph.KEY) : Glyph.BACK).icon());
        if (noStars()) {
            emptyTitle.setText("Your favorites");
            emptyText.setText("Select the star on any login or note to keep it here.");
            emptyIcon.setContent(Glyph.STAR.icon().getContent());
            emptyAction.setText("Browse all items");
            emptyAction.setGraphic(Glyph.NEXT.icon());
        } else if (shelf == Shelf.LOGINS && data.itemCount() == data.noteCount()) {
            emptyVault = true;
            emptyTitle.setText("Create your first login");
            emptyText.setText("Keep your account details in the vault.");
            emptyAction.setText("New login");
            emptyAction.setGraphic(Glyph.KEY.icon());
        }
        emptyAction.setVisible(true);
        table.getSelectionModel().clearSelection();
        table.getItems().setAll(data.items());
        if (!data.items().isEmpty() && (!narrow || preferred != null)) {
            Item first = data.items().stream().filter(i -> i.id().equals(preferred))
                    .findFirst().orElse(data.items().getFirst());
            table.getSelectionModel().select(first);
            table.scrollTo(first);
        }
        updating = false;
        select(selected());
    }

    private void updateChoices(Listing data, Category choice) {
        choices = List.copyOf(data.counts().keySet());
        var options = new ArrayList<>(choices);
        options.addFirst(Category.ALL);
        if (!options.equals(filter.getItems())) filter.getItems().setAll(options);
        filter.setValue(choice);
    }

    private SVGPath icon(String path) {
        var shape = new SVGPath();
        shape.setContent(path);
        shape.getStyleClass().add("icon");
        return shape;
    }

    private void highlightNav(Button button) {
        if (railTarget == button) return;
        railTarget = button;
        if (railSlide != null) railSlide.stop();
        selectionRail.translateYProperty().unbind();
        var center = button.layoutYProperty().add(button.heightProperty().subtract(selectionRail.getHeight()).divide(2));
        if (visual.motion() == Motion.GLIDE && button.getHeight() > 0 && selectionRail.getScene() != null) {
            railSlide = new javafx.animation.TranslateTransition(Duration.millis(180), selectionRail);
            railSlide.setToY(center.get());
            railSlide.setOnFinished(_ -> selectionRail.translateYProperty().bind(center));
            railSlide.play();
        } else selectionRail.translateYProperty().bind(center);
    }

    private void navigation(Listing data, Category choice) {
        boolean managing = categoryPage != null;
        highlightNav(home != null ? dashboard : managing ? manage : shelf == Shelf.NOTES ? notes : all);
        if (library().unavailable()) notifyUser("Local display preferences unavailable. Check folder permissions.", false);
        navButton(all, icon("M0 0 H6 V6 H0 Z M10 0 H16 V6 H10 Z M0 10 H6 V16 H0 Z M10 10 H16 V16 H10 Z"),
                "All items", data.itemCount(), !managing && home == null && shelf != Shelf.NOTES);
        navButton(notes, icon("M1 1 H10 L15 6 V18 H1 Z M10 1 V6 H15 M5 10 H11 M5 14 H9"),
                "Secure Notes", data.noteCount(), !managing && home == null && shelf == Shelf.NOTES);
        navButton(manage, icon("M0 2 H6 L9 5 H17 V16 H0 Z M0 8 H17"),
                "Categories", Math.max(0, data.groups().size() - 1), managing);
        renderSidebarCategories(data, choice);
    }

    private void renderSidebarCategories(Listing data, Category choice) {
        sidebarData = new Listing(List.of(), data.groups(), data.notesOnly());
        sidebarChoice = choice;
        categories.getChildren().clear();
        var order = library().current().order();
        var priority = new java.util.HashMap<Integer, Integer>();
        for (int i = 0; i < order.size(); i++) priority.put(order.get(i), i);
        var visibleGroups = data.groups().stream()
                .filter(group -> showSidebarCategory(group, choice))
                .sorted(Comparator.comparing((CategorySummary group) -> !context.sidebarPins.contains(group.category().id()))
                        .thenComparingInt(group -> priority.getOrDefault(group.category().id(), Integer.MAX_VALUE)))
                .toList();
        if (home != null) home.updateCategories(visibleGroups, visual);
        var movable = visibleGroups.stream().map(CategorySummary::category).map(Category::id)
                .filter(Objects::nonNull).toList();
        for (CategorySummary group : visibleGroups) {
            Category category = group.category();
            int count = data.notesOnly() ? group.notes() : group.total();
            boolean pinned = context.sidebarPins.contains(category.id());
            var button = new Button();
            button.setUserData(category);
            button.setMaxWidth(Double.MAX_VALUE);
            var marker = new Label();
            ItemCells.categoryMark(marker, category, style(category));
            navButton(button, marker, category.name(), count, category.equals(choice));
            if (pinned) {
                var pin = Glyph.PIN.icon();
                pin.getStyleClass().add("pin-mark");
                ((HBox) button.getGraphic()).getChildren().add(2, pin);
            }
            if (pinned) button.setAccessibleText(button.getAccessibleText() + ", pinned");
            button.setOnAction(e -> {
                if (categoryPage != null || toolsOpen()) showItems(false, category);
                else filter.setValue(category);
            });
            if (category.id() != null) {
                button.setContextMenu(categoryMenu(category, pinned, movable));
                button.setTooltip(new Tooltip("Drag to reorder within this group, or right-click for options"));
                enableReorder(button, category, movable);
            }
            categories.getChildren().add(button);
        }
    }

    private boolean showSidebarCategory(CategorySummary group, Category choice) {
        Category category = group.category();
        if (category.equals(choice) || context.sidebarPins.contains(category.id())) return true;
        if (category.equals(Category.NONE)) return (shelf == Shelf.NOTES && !toolsOpen() && categoryPage == null ? group.notes() : group.total()) > 0;
        return !group.legacyDefault() || group.total() > 0;
    }

    private boolean sameGroup(int a, int b) {
        return context.sidebarPins.contains(a) == context.sidebarPins.contains(b);
    }

    private void enableReorder(Button button, Category target, List<Integer> ids) {
        button.setOnDragDetected(e -> {
            if (!e.isPrimaryButtonDown()) return;
            button.disarm();
            button.startFullDrag();
            e.consume();
        });
        button.setOnMouseDragEntered(e -> {
            if (e.getGestureSource() instanceof Button source && source != button
                    && source.getUserData() instanceof Category from && sameGroup(from.id(), target.id())) {
                button.getStyleClass().add("drop-target");
            }
        });
        button.setOnMouseDragExited(_ -> button.getStyleClass().remove("drop-target"));
        button.setOnMouseDragReleased(e -> {
            button.getStyleClass().remove("drop-target");
            if (e.getGestureSource() instanceof Button source && source.getUserData() instanceof Category from)
                reorder(ids, from.id(), target.id());
        });
    }

    private void reorder(List<Integer> ids, int id, int target) {
        if (id == target || !sameGroup(id, target)) return;
        var next = new ArrayList<>(ids);
        int destination = next.indexOf(target);
        if (destination < 0 || !next.remove(Integer.valueOf(id))) return;
        next.add(destination, id);
        tasks.run(() -> {
            if (!context.auth.isCurrent(session)) throw new IllegalStateException();
            library().reorder(next);
            return id;
        }, moved -> {
            renderSidebarCategories(sidebarData, sidebarChoice);
            if (!overlay.isVisible()) categories.getChildren().stream()
                    .filter(node -> Objects.equals(((Category) node.getUserData()).id(), moved))
                    .findFirst().ifPresent(Node::requestFocus);
        }, _ -> notifyUser("Could not save the category order.", false));
    }

    private MenuItem moveOption(List<Integer> ids, int id, int direction) {
        var item = new MenuItem(direction < 0 ? "Move up" : "Move down", (direction < 0 ? Glyph.UP : Glyph.DOWN).icon());
        int index = ids.indexOf(id) + direction;
        if (index < 0 || index >= ids.size() || !sameGroup(id, ids.get(index))) item.setDisable(true);
        else item.setOnAction(_ -> reorder(ids, id, ids.get(index)));
        return item;
    }

    private ContextMenu categoryMenu(Category category, boolean pinned, List<Integer> ids) {
        var pin = new MenuItem(pinned ? "Unpin" : "Pin to top", Glyph.PIN.icon());
        pin.setOnAction(event -> {
            context.sidebarPins.set(category.id(), !pinned);
            renderSidebarCategories(sidebarData, sidebarChoice);
            categories.getChildren().stream().filter(node -> category.equals(node.getUserData()))
                    .findFirst().ifPresent(Node::requestFocus);
        });
        var rename = new MenuItem("Rename…", Glyph.EDIT.icon());
        rename.setOnAction(event -> editSidebarCategory(category, CategoriesController::edit));
        var delete = new MenuItem("Delete…", Glyph.DELETE.icon());
        delete.setOnAction(event -> editSidebarCategory(category, CategoriesController::delete));
        var customize = new MenuItem("Customize…", Glyph.AUTO.icon());
        customize.setOnAction(_ -> editSidebarCategory(category, CategoriesController::edit));
        return new ContextMenu(pin, moveOption(ids, category.id(), -1), moveOption(ids, category.id(), 1),
                new SeparatorMenuItem(), customize, rename, delete);
    }

    private void editSidebarCategory(Category category, Consumer<CategoriesController> action) {
        openCategories(category, controller -> {
            if (controller.hasSelected(category)) action.accept(controller);
        });
    }

    void removeCategoryPin(Category category) {
        context.sidebarPins.set(category.id(), false);
    }

    private void navButton(Button button, Node symbol, String text, int count, boolean active) {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var amount = new Label(Integer.toString(count));
        amount.getStyleClass().addAll("muted", "small");
        visible(amount, visual.showCounts());
        amount.getStyleClass().add("nav-count");
        var iconBox = new StackPane(symbol);
        iconBox.setMinWidth(16);
        var name = new Label(text);
        name.setMinWidth(0);
        amount.setMinWidth(Region.USE_PREF_SIZE);
        var row = new HBox(8, iconBox, name, spacer, amount);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefWidth(180);
        row.maxWidthProperty().bind(button.widthProperty().subtract(24));
        button.setGraphic(row);
        button.setAccessibleText(text + ", " + count);
        button.getStyleClass().setAll("button", "nav");
        if (active) button.getStyleClass().add("active");
    }

    private boolean noStars() {
        return shelf == Shelf.FAVORITES && Category.ALL.equals(filter.getValue()) && search.getText().isBlank();
    }

    @FXML private void emptyAction() {
        if (noStars()) all();
        else if (emptyVault) add();
        else reset(null);
    }

    private void select(Item item) {
        clearDetails();
        visible(inspector, !narrow && item != null);
        if (item != null && !narrow) read(item);
    }

    @FXML private void view() {
        if (selected() != null && !overlay.isVisible()) read(selected());
    }

    private void read(Item item) {
        cancelRead.run();
        cancelRead = tasks.run(() -> context.vault.read(session, item.id()), data -> {
            if (!item.equals(selected()) || overlay.isVisible()) return;
            displayDetails(item.id(), data, narrow);
        }, e -> showError("Could not read this item. Its encrypted data may be damaged."));
    }

    private void displayDetails(UUID id, EntryData data, boolean inDialog) {
        try {
            details = new DetailsController(this, id, data, inDialog);
            var panel = Navigator.load("details", details);
            if (inDialog) {
                var box = new StackPane(panel);
                box.setMaxSize(432, 550);
                modal(box);
                details.focusClose();
            } else {
                inspector.getChildren().setAll(panel);
                Appearance.enter(panel, preferences().motion(), 12, 0);
            }
        } catch (IOException e) {
            clearDetails();
            if (auditPage != null) auditPage.openFailed();
            else if (home != null) home.error("Could not open item details.");
            else showError("Could not open item details.");
        }
    }

    private void clearDetails() {
        cancelRead.run();
        if (details != null) details.clear();
        details = null;
        inspector.getChildren().clear();
    }

    @FXML private void add() { openEditor(null, null, shelf == Shelf.NOTES ? EntryType.NOTE : EntryType.LOGIN); }

    @FXML private void addNote() { openEditor(null, null, EntryType.NOTE); }

    void edit(UUID id, EntryData data) { openEditor(id, data, data.type()); }

    private void openEditor(UUID id, EntryData data, EntryType type) {
        if (writing || editor != null) return;
        clearDetails();
        try {
            editor = new EditorController(this, choices, home == null ? filter.getValue() : Category.ALL, data, type);
            editingId = id;
            editorPane = Navigator.load("editor", editor);
            modal(editorPane);
        } catch (IOException e) {
            editor = null;
            dismiss();
            showError("Could not open the editor.");
        }
    }

    void save(EntryData data, boolean editing) {
        if (writing) return;
        UUID id = editing ? editingId : null;
        writing = true;
        tasks.run(() -> {
            UUID saved = id;
            if (!editing) saved = context.vault.create(session, data);
            else context.vault.update(session, id, data);
            library().changed(saved, false);
            return saved;
        }, saved -> {
            writing = false;
            clearModal();
            if (auditPage != null) {
                auditPage.focus();
                auditPage.refresh();
            } else if (home != null) home.refresh();
            else if (!editing && (shelf == Shelf.FAVORITES || shelf == Shelf.LOGINS && data instanceof NoteData)) all();
            else reset(saved);
            notifyUser(editing ? "Changes saved" : data instanceof NoteData ? "Note saved" : "Login saved", true);
        }, e -> {
            writing = false;
            editor.failed(e);
        });
    }

    void confirmDelete(UUID id, boolean note) {
        clearDetails();
        Label heading = new Label(note ? "Delete this note?" : "Delete this item?");
        heading.getStyleClass().add("subheading");
        Label warning = new Label(note ? "This permanently removes the encrypted note."
                : "This permanently removes the saved login and note.");
        warning.setWrapText(true);
        Button cancel = new Button("Cancel");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> dismiss());
        Button remove = new Button(note ? "Delete note" : "Delete item");
        remove.setId("confirmDelete");
        remove.getStyleClass().add("danger");
        var actions = new HBox(12, cancel, remove);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var dialog = new VBox(18, heading, warning, actions);
        dialog.getStyleClass().add("dialog-card");
        dialog.setMaxSize(420, Region.USE_PREF_SIZE);
        remove.setOnAction(e -> {
            if (writing) return;
            writing = true;
            dialog.setDisable(true);
            remove.setText("Deleting…");
            tasks.run(() -> {
                context.vault.delete(session, id);
                library().changed(id, true);
                return id;
            }, deleted -> {
                writing = false;
                clearModal();
                if (auditPage != null) {
                    auditPage.focus();
                    auditPage.refresh();
                } else if (home != null) home.refresh();
                else refresh(null);
                notifyUser("Item deleted", true);
            }, error -> {
                writing = false;
                dismiss();
                if (auditPage != null) auditPage.openFailed();
                else if (home != null) home.error("Could not delete this item.");
                else showError("Could not delete the item. Refresh the list and try again.");
            });
        });
        modal(dialog);
        cancel.requestFocus();
    }

    void modal(Node node) {
        hideToast();
        debounce.stop();
        cancelList.run();
        table.setDisable(false);
        workspace.setDisable(true);
        overlay.getChildren().setAll(node);
        node.addEventFilter(KeyEvent.KEY_PRESSED, VaultController::activateFocusedButton);
        visible(overlay, true);
        Appearance.enter(node, preferences().motion(), 0, 14);
        Platform.runLater(() -> {
            Node title = node.lookup("#title");
            if (title instanceof TextField) title.requestFocus();
        });
    }

    private static void activateFocusedButton(KeyEvent event) {
        if (event.getCode() == KeyCode.ENTER && event.getTarget() instanceof Button button) {
            event.consume();
            button.fire();
        }
    }

    @FXML void quickTour() {
        if (overlay.isVisible()) return;
        var controller = new TourController(preferences().motion(), () -> {
            context.completeTour();
            dismiss();
        });
        try {
            var panel = Navigator.load("tour", controller);
            tour = controller;
            modal(panel);
            controller.focus();
        } catch (IOException e) {
            controller.close();
            showError("Could not open the quick tour.");
        }
    }

    void dismiss() {
        if (writing) return;
        clearModal();
        if (auditPage != null) {
            auditPage.focus();
            return;
        }
        if (home != null) {
            dashboard.requestFocus();
            return;
        }
        if (generatorPage != null) {
            generatorPage.focus();
            return;
        }
        if (categoryPage != null) {
            categoryPage.focus();
            return;
        }
        table.requestFocus();
        refresh(selected() == null ? null : selected().id());
    }

    void clearModal() {
        if (setupWindow != null) {
            lock.watch(shell);
            setupWindow.hide();
            setupWindow = null;
        }
        if (tour != null) tour.close();
        tour = null;
        if (backupDialog != null) backupDialog.close();
        backupDialog = null;
        if (editorGenerator != null) editorGenerator.close();
        editorGenerator = null;
        if (editor != null) editor.clear();
        editor = null;
        editorPane = null;
        editingId = null;
        clearDetails();
        overlay.getChildren().clear();
        visible(overlay, false);
        workspace.setDisable(false);
    }

    private void showError(String text) {
        status.setText(text);
        visible(status, !text.isEmpty());
    }

    @FXML private void logout() { navigator.logout(); }

    void close() {
        updating = true;
        debounce.stop();
        toastTimeout.stop();
        if (railSlide != null) railSlide.stop();
        if (lock != null) lock.close();
        tasks.close();
        clipboard.close();
        if (overlay != null) clearModal();
        leaveTools();
        if (categoryPage != null) categoryPage.clear();
        if (table != null) {
            table.getSelectionModel().clearSelection();
            table.getItems().clear();
        }
        if (search != null) search.clear();
        if (owner != null) owner.setText("");
        if (avatar != null) avatar.setText("");
        if (greeting != null) greeting.setText("");
    }
}
