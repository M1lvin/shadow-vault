package kg.ecla.shadowvault.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Arc;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.model.DashboardLayout.Block;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.VaultService;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;

/** Only searchable item metadata and counts are rendered here. */
final class DashboardController implements AutoCloseable {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);
    @FXML private StackPane horizon;
    @FXML private Button loginCard, noteCard, starCard, dashLogin, dashNote, seeStars, seeRecent,
            reviewSecurity, dashBackup;
    @FXML private Label today, welcome, dashStatus, auditHeading, starHeading, recentHeading,
            backupHeading, checkedTotal, clearTotal, flaggedTotal, reuseTotal, backupDate;
    @FXML private HBox favoriteTiles, metrics;
    @FXML private VBox board, leftColumn, rightColumn, favoritesPanel, recentPanel, securityPanel,
            backupPanel, actionsPanel, categoriesPanel, categoryRows, blankBoard;
    @FXML private GridPane columns;
    @FXML private Button customizeDashboard, addDashBlocks, dashGenerator, dashCategory, dashLock, dashManage;
    @FXML private Label actionsHeading, categoriesHeading;
    @FXML private VBox recentRows;
    @FXML private Arc auditArc;
    @FXML private javafx.scene.shape.Circle auditTrack;
    private final VaultController vault;
    private final VaultService service;
    private final Tasks tasks;
    private final Session session;
    private final Clock clock;
    private Map<Block, Node> blocks;
    private DashboardLayout layout;
    private List<CategorySummary> categories = List.of();
    private Landscape art;
    private Runnable cancelItems = () -> {}, cancelAudit = () -> {};
    private List<Item> items = List.of();
    private boolean ready;

    DashboardController(VaultController vault, VaultService service, Tasks tasks, Session session, Clock clock) {
        this.vault = vault;
        this.service = service;
        this.tasks = tasks;
        this.session = session;
        this.clock = clock;
    }

    @FXML private void initialize() {
        var p = vault.preferences();
        art = new Landscape(Landscape.Size.BANNER, p.theme(), p.rounded());
        horizon.getChildren().addFirst(art);
        starHeading.setGraphic(Glyph.STAR.icon());
        recentHeading.setGraphic(Glyph.CLOCK.icon());
        auditHeading.setGraphic(Glyph.SHIELD.icon());
        backupHeading.setGraphic(Glyph.CLOUD.icon());
        dashLogin.setGraphic(Glyph.KEY.icon());
        dashNote.setGraphic(Glyph.PAPER.icon());
        dashLogin.setOnAction(_ -> vault.newDashboardItem(false));
        dashNote.setOnAction(_ -> vault.newDashboardItem(true));
        loginCard.setOnAction(_ -> vault.logins());
        noteCard.setOnAction(_ -> vault.notes());
        starCard.setOnAction(_ -> vault.favorites());
        seeStars.setOnAction(_ -> vault.favorites());
        seeRecent.setOnAction(_ -> vault.recent());
        reviewSecurity.setOnAction(_ -> vault.securityCenter());
        dashBackup.setOnAction(_ -> vault.backup());
        customizeDashboard.setGraphic(Glyph.SLIDERS.icon());
        customizeDashboard.setTooltip(new Tooltip("Customize dashboard"));
        customizeDashboard.setOnAction(_ -> vault.customizeDashboard());
        horizon.widthProperty().addListener((_, _, width) -> customizeDashboard.setContentDisplay(
                width.doubleValue() < 860 ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT));
        addDashBlocks.setGraphic(Glyph.PLUS.icon());
        addDashBlocks.setOnAction(_ -> vault.customizeDashboard());
        actionsHeading.setGraphic(Glyph.AUTO.icon());
        categoriesHeading.setGraphic(Glyph.FOLDER.icon());
        dashGenerator.setGraphic(Glyph.KEY.icon());
        dashCategory.setGraphic(Glyph.PLUS.icon());
        dashLock.setGraphic(Glyph.LOCK.icon());
        dashGenerator.setOnAction(_ -> vault.generator());
        dashCategory.setOnAction(_ -> vault.addCategory());
        dashLock.setOnAction(_ -> vault.lockVault());
        dashManage.setOnAction(_ -> vault.manage());
        blocks = Map.of(LOGINS, loginCard, NOTES, noteCard, STARS, starCard,
                FAVORITES, favoritesPanel, RECENT, recentPanel, SECURITY, securityPanel, BACKUP, backupPanel,
                ACTIONS, actionsPanel, CATEGORIES, categoriesPanel);
        applyLayout(vault.dashboardLayout());
        preview(p);
    }

    void focusCustomize() { customizeDashboard.requestFocus(); }

    void applyLayout(DashboardLayout next) {
        var previous = layout;
        layout = next;
        metrics.getChildren().setAll(layout.counters().stream().map(blocks::get).toList());
        leftColumn.getChildren().clear();
        rightColumn.getChildren().clear();
        leftColumn.getChildren().addAll(layout.left().stream().map(blocks::get).toList());
        rightColumn.getChildren().addAll(layout.right().stream().map(blocks::get).toList());

        // A single occupied column always takes the full available width.
        boolean left = !layout.left().isEmpty(), right = !layout.right().isEmpty();
        int width = left && right ? 50 + weight(layout.left()) - weight(layout.right()) : left ? 100 : 0;
        columns.setHgap(left && right ? 16 : 0);
        columns.getColumnConstraints().get(0).setPercentWidth(width);
        columns.getColumnConstraints().get(1).setPercentWidth(100 - width);
        board.getChildren().removeAll(metrics, columns, blankBoard);
        if (!layout.below() && !layout.counters().isEmpty()) board.getChildren().add(metrics);
        if (left || right) board.getChildren().add(columns);
        if (layout.below() && !layout.counters().isEmpty()) board.getChildren().add(metrics);
        if (!left && !right && layout.counters().isEmpty()) board.getChildren().add(blankBoard);
        if (previous != null) {
            render(vault.preferences());
            updateCategories(categories, vault.preferences());
            if (previous.contains(SECURITY) != layout.contains(SECURITY)) refreshAudit();
            Appearance.enter(board, vault.preferences().motion(), 0, 8);
        }
    }

    private static int weight(List<Block> column) {
        return column.contains(RECENT) || column.contains(FAVORITES) ? 9 : 0;
    }

    void updateCategories(List<CategorySummary> groups, Preferences p) {
        categories = groups;
        categoryRows.getChildren().clear();
        if (!layout.contains(CATEGORIES)) return;
        for (var group : groups.stream().filter(g -> g.category().id() != null).limit(3).toList()) {
            var category = group.category();
            var icon = new Label();
            ItemCells.categoryMark(icon, category, vault.style(category));
            var name = new Label(category.name());
            name.getStyleClass().add("field-label");
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            var content = new HBox(10, icon, name);
            content.setAlignment(Pos.CENTER_LEFT);
            if (p.showCounts()) {
                var count = new Label(Integer.toString(group.total()));
                count.getStyleClass().add("muted");
                content.getChildren().add(count);
            }
            var button = new Button();
            button.setGraphic(content);
            button.setAccessibleText("Open " + category.name());
            button.getStyleClass().add("dash-action");
            button.setMinWidth(0);
            button.setMaxWidth(Double.MAX_VALUE);
            content.prefWidthProperty().bind(button.widthProperty().subtract(30));
            content.maxWidthProperty().bind(content.prefWidthProperty());
            button.setOnAction(_ -> vault.showItems(false, category));
            categoryRows.getChildren().add(button);
        }
        if (categoryRows.getChildren().isEmpty()) {
            var add = new Button("New category", Glyph.PLUS.icon());
            add.setOnAction(_ -> vault.addCategory());
            categoryRows.getChildren().add(add);
        }
    }

    void preview(Preferences p) {
        art.setTheme(p.theme(), p.rounded());
        art.setManaged(p.landscape());
        art.setVisible(p.landscape());
        art.live(p);
        horizon.getStyleClass().remove("scenic");
        if (p.landscape()) horizon.getStyleClass().add("scenic");
        String date = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH).format(LocalDate.now(clock));
        today.setText("DASHBOARD   /   " + date.toUpperCase(Locale.ENGLISH));
        welcome.setText(vault.greeting());
        if (ready) {
            render(p);
            updateCategories(categories, p);
        }
    }

    boolean ready() { return ready; }

    void refresh() {
        cancelItems.run();
        dashStatus.setVisible(false);
        dashStatus.setManaged(false);
        ready = false;
        dashLogin.setDisable(true);
        dashNote.setDisable(true);
        var library = vault.library().current();
        backupDate.setText(library.backup() == null ? "No backup recorded on this device"
                : "Last saved here  ·  " + DATE.format(library.backup()));
        cancelItems = tasks.run(() -> {
            var all = service.list(session, "", Category.ALL);
            return new Listing(all.items().stream().sorted(library.byUpdate()).toList(), all.groups(), false);
        }, result -> {
            items = result.items();
            ready = true;
            vault.dashboardLoaded(result);
            dashLogin.setDisable(false);
            dashNote.setDisable(false);
            render(vault.preferences());
        }, _ -> error("Could not load your items. Select Dashboard to retry."));
        refreshAudit();
    }

    private void refreshAudit() {
        cancelAudit.run();
        if (!layout.contains(SECURITY)) return;
        checkedTotal.setText("…");
        clearTotal.setText("Checking…");
        flaggedTotal.setText("");
        reuseTotal.setText("");
        auditTrack.getStyleClass().remove("attention");
        auditArc.setLength(0);
        cancelAudit = tasks.run(() -> service.audit(session), report -> {
            int total = report.checked();
            int clear = total - report.attention();
            checkedTotal.setText(String.valueOf(total));
            clearTotal.setText(clear + " unflagged");
            flaggedTotal.setText(report.attention() + " flagged");
            reuseTotal.setText(report.reused() + " reused");
            auditArc.setLength(total == 0 ? 0 : -360.0 * clear / total);
            auditTrack.getStyleClass().remove("attention");
            if (report.attention() != 0) auditTrack.getStyleClass().add("attention");
        }, _ -> {
            auditTrack.getStyleClass().remove("attention");
            checkedTotal.setText("—");
            auditArc.setLength(0);
            clearTotal.setText("Unavailable");
            flaggedTotal.setText("");
            reuseTotal.setText("");
        }, true);
    }

    void render(Preferences p) {
        if (!ready) return;
        List<Item> starred = items.stream().filter(item -> vault.favorite(item.id())).toList();
        long notes = items.stream().filter(item -> item.type() == EntryType.NOTE).count();
        metric(loginCard, Glyph.KEY, "Logins", items.size() - notes);
        metric(noteCard, Glyph.PAPER, "Secure notes", notes);
        metric(starCard, Glyph.STAR, "Favorites", starred.size());
        favoriteTiles.getChildren().clear();
        recentRows.getChildren().clear();
        if (layout.contains(FAVORITES)) {
            for (var item : starred.stream().limit(2).toList()) favoriteTiles.getChildren().add(row(item, true, p));
        }
        if (layout.contains(RECENT)) {
            for (var item : items.stream().limit(4).toList()) recentRows.getChildren().add(row(item, false, p));
        }
        if (layout.contains(FAVORITES) && starred.isEmpty()) {
            favoriteTiles.getChildren().add(hint("Select a star in All items to keep a login or note here.",
                    vault::all, Glyph.STAR));
        }
        if (layout.contains(RECENT) && items.isEmpty()) {
            recentRows.getChildren().add(hint("Create your first login", () -> vault.newDashboardItem(false), Glyph.KEY));
        }
    }

    private Button hint(String text, Runnable action, Glyph glyph) {
        var button = new Button(text, glyph.icon());
        button.getStyleClass().add("dash-hint");
        button.setWrapText(true);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(_ -> action.run());
        HBox.setHgrow(button, Priority.ALWAYS);
        return button;
    }

    private static void metric(Button button, Glyph glyph, String name, long count) {
        var icon = new StackPane(glyph.icon());
        icon.getStyleClass().add("metric-symbol");
        var value = new Label(Long.toString(count));
        value.getStyleClass().add("metric-value");
        var caption = new Label(name);
        caption.getStyleClass().addAll("muted", "small");
        var text = new VBox(0, value, caption);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        var row = new HBox(12, icon, text, Glyph.NEXT.icon());
        row.setAlignment(Pos.CENTER_LEFT);
        row.prefWidthProperty().bind(button.widthProperty().subtract(36));
        button.setGraphic(row);
        button.setAccessibleText(name + ", " + count);
    }

    private Button row(Item item, boolean tile, Preferences p) {
        var badge = new Label();
        ItemCells.itemBadge(badge, item.title(), item.type() == EntryType.NOTE);
        var title = new Label(item.title());
        title.getStyleClass().add("field-label");
        var caption = new Label(item.type() == EntryType.NOTE ? "Secure note"
                : p.showWebsites() && !item.website().isBlank() ? item.website() : "Login");
        caption.getStyleClass().addAll("small", "muted");
        var text = new VBox(1, title, caption);
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        var button = new Button();
        var row = new HBox(10, badge, text);
        row.setAlignment(Pos.CENTER_LEFT);
        row.prefWidthProperty().bind(button.widthProperty().subtract(26));
        row.maxWidthProperty().bind(row.prefWidthProperty());
        if (!tile) {
            var date = new Label(DATE.format(item.updated()));
            date.getStyleClass().addAll("muted", "small");
            date.setMinWidth(Region.USE_PREF_SIZE);
            row.getChildren().add(date);
        }
        button.setGraphic(row);
        button.getStyleClass().add(tile ? "favorite-tile" : "recent-row");
        button.setAccessibleText("Open " + item.title());
        button.setMinWidth(0);
        button.setPrefWidth(180);
        button.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(button, Priority.ALWAYS);
        button.setOnAction(_ -> vault.openDashboardItem(item));
        return button;
    }

    void error(String text) {
        dashStatus.setText(text);
        dashStatus.setVisible(true);
        dashStatus.setManaged(true);
    }

    @Override public void close() {
        tasks.close();
        items = List.of();
        favoriteTiles.getChildren().clear();
        recentRows.getChildren().clear();
        categoryRows.getChildren().clear();
        categories = List.of();
        welcome.setText("");
    }
}
