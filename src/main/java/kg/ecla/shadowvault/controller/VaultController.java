package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.security.Session;

final class VaultController {
    @FXML private StackPane shell, overlay, inspector;
    @FXML private BorderPane workspace;
    @FXML private Label counter, avatar, owner, emptyTitle, emptyText, status;
    @FXML private Button add, emptyAction, view, all;
    @FXML private ComboBox<Category> filter;
    @FXML private TextField search;
    @FXML private VBox categories;
    @FXML private TableView<Item> table;
    @FXML private TableColumn<Item, Item> nameColumn;
    @FXML private TableColumn<Item, Category> categoryColumn;
    @FXML private TableColumn<Item, String> dateColumn;

    private final AppContext context;
    private final Navigator navigator;
    private final Session session;
    private final Tasks tasks;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(180));
    private Runnable cancelList = () -> {}, cancelRead = () -> {};
    private List<Category> choices = List.of();
    private DetailsController details;
    private EditorController editor;
    private boolean updating, narrow, emptyVault, writing;

    VaultController(AppContext context, Navigator navigator, Session session) {
        this.context = context;
        this.navigator = navigator;
        this.session = session;
        tasks = new Tasks(context, () -> context.auth.isCurrent(session));
    }

    @FXML private void initialize() {
        avatar.setText(ItemCells.initial(session.username()));
        owner.setText(session.username());
        add.setDisable(true);
        filter.setValue(Category.ALL);
        ItemCells.configure(table, nameColumn, categoryColumn, dateColumn);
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
        shell.widthProperty().addListener((_, _, width) -> resize(width.doubleValue()));
        resize(0);
        refresh(null);
    }

    boolean narrow() { return narrow; }

    private void resize(double width) {
        boolean compact = width < 1140;
        if (narrow == compact && width != 0) return;
        narrow = compact;
        visible(view, narrow);
        if (overlay.isVisible() && details != null) dismiss();
        if (!overlay.isVisible()) select(selected());
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    private Item selected() { return table.getSelectionModel().getSelectedItem(); }

    @FXML private void all() { reset(null); }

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
        cancelList = tasks.run(() -> context.vault.list(session, query, choice),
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
        updating = true;
        table.setDisable(false);
        add.setDisable(false);
        emptyVault = data.total() == 0;
        counter.setText(data.items().size() == data.total() ? data.total() + (data.total() == 1 ? " item" : " items")
                : data.items().size() + " of " + data.total());
        choices = List.copyOf(data.counts().keySet());
        var options = new ArrayList<>(choices);
        options.addFirst(Category.ALL);
        if (!options.equals(filter.getItems())) {
            filter.getItems().setAll(options);
            filter.setValue(choice);
        }
        navigation(data, choice);
        emptyTitle.setText(emptyVault ? "Create your first item" : "No matching items");
        emptyText.setText(emptyVault ? "Save a login to get started." : "Try another search or category.");
        emptyAction.setText(emptyVault ? "New item" : "Clear filters");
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

    private void navigation(Listing data, Category choice) {
        var grid = new SVGPath();
        grid.setContent("M0 0 H6 V6 H0 Z M10 0 H16 V6 H10 Z M0 10 H6 V16 H0 Z M10 10 H16 V16 H10 Z");
        grid.getStyleClass().add("icon");
        navButton(all, grid, "All items", data.total(), Category.ALL.equals(choice));
        categories.getChildren().clear();
        data.counts().forEach((category, count) -> {
            var button = new Button();
            button.setMaxWidth(Double.MAX_VALUE);
            var dot = new Region();
            dot.getStyleClass().addAll("category-dot", "dot-" + category.id());
            navButton(button, dot, category.name(), count, category.equals(choice));
            button.setOnAction(e -> filter.setValue(category));
            categories.getChildren().add(button);
        });
    }

    private void navButton(Button button, Node symbol, String text, int count, boolean active) {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var amount = new Label(Integer.toString(count));
        amount.getStyleClass().addAll("muted", "small");
        var iconBox = new StackPane(symbol);
        iconBox.setMinWidth(16);
        var row = new HBox(10, iconBox, new Label(text), spacer, amount);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefWidth(158);
        button.setGraphic(row);
        button.setAccessibleText(text + ", " + count);
        button.getStyleClass().setAll("button", "nav");
        if (active) button.getStyleClass().add("active");
    }

    @FXML private void emptyAction() {
        if (emptyVault) add();
        else all();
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
            try {
                details = new DetailsController(this, data);
                var panel = Navigator.load("details", details);
                if (narrow) {
                    var box = new StackPane(panel);
                    box.setMaxSize(432, 550);
                    modal(box);
                } else {
                    inspector.getChildren().setAll(panel);
                }
            } catch (IOException e) {
                details = null;
                showError("Could not open item details.");
            }
        }, e -> showError("Could not read this item. Its encrypted data may be damaged."));
    }

    private void clearDetails() {
        cancelRead.run();
        if (details != null) details.clear();
        details = null;
        inspector.getChildren().clear();
    }

    @FXML private void add() { edit(null); }

    void edit(LoginData data) {
        if (writing || editor != null) return;
        clearDetails();
        try {
            editor = new EditorController(this, choices, filter.getValue(), data);
            modal(Navigator.load("editor", editor));
        } catch (IOException e) {
            editor = null;
            dismiss();
            showError("Could not open the editor.");
        }
    }

    void save(LoginData data, boolean editing) {
        if (writing) return;
        UUID id = editing ? selected().id() : null;
        writing = true;
        tasks.run(() -> {
            if (!editing) return context.vault.create(session, data);
            context.vault.update(session, id, data);
            return id;
        }, saved -> {
            writing = false;
            clearModal();
            reset(saved);
        }, e -> {
            writing = false;
            editor.failed(e);
        });
    }

    void confirmDelete() {
        UUID id = selected().id();
        clearDetails();
        Label heading = new Label("Delete this item?");
        heading.getStyleClass().add("subheading");
        Label warning = new Label("This permanently removes the saved login and note.");
        warning.setWrapText(true);
        Button cancel = new Button("Cancel");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> dismiss());
        Button remove = new Button("Delete item");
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
                return id;
            }, deleted -> {
                writing = false;
                clearModal();
                refresh(null);
            }, error -> {
                writing = false;
                dismiss();
                showError("Could not delete the item. Refresh the list and try again.");
            });
        });
        modal(dialog);
        cancel.requestFocus();
    }

    private void modal(Node node) {
        debounce.stop();
        cancelList.run();
        table.setDisable(false);
        workspace.setDisable(true);
        overlay.getChildren().setAll(node);
        visible(overlay, true);
        Platform.runLater(() -> {
            Node title = node.lookup("#title");
            if (title instanceof TextField) title.requestFocus();
        });
    }

    void dismiss() {
        if (writing) return;
        clearModal();
        table.requestFocus();
        refresh(selected() == null ? null : selected().id());
    }

    private void clearModal() {
        if (editor != null) editor.clear();
        editor = null;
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
        tasks.close();
        if (overlay != null) clearModal();
        if (table != null) {
            table.getSelectionModel().clearSelection();
            table.getItems().clear();
        }
        if (search != null) search.clear();
        if (owner != null) owner.setText("");
        if (avatar != null) avatar.setText("");
    }
}
