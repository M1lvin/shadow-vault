package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.text.Normalizer;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Item;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.VaultService;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

final class ActionsController {
    record Action(String title, String key, Runnable open, Item item) {
        Action(String title, String key, Runnable open) { this(title, key, open, null); }
        @Override public String toString() { return title; }
    }

    @FXML private TextField actionSearch;
    @FXML private ListView<Action> actionResults;
    private final java.util.function.BiConsumer<Item, Boolean> copy;
    private final List<Action> actions;
    private final Runnable dismiss;
    private final PauseTransition delay = new PauseTransition(Duration.millis(150));
    private Tasks lookup;
    private Runnable cancel = () -> {};

    ActionsController(List<Action> actions, Runnable dismiss, java.util.function.BiConsumer<Item, Boolean> copy) {
        this.copy = copy;
        this.actions = actions;
        this.dismiss = dismiss;
    }

    @FXML private void initialize() {
        actionResults.setCellFactory(view -> new ActionCell());
        actionSearch.textProperty().addListener((_, _, query) -> filter(query));
        actionSearch.addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
        actionResults.addEventFilter(KeyEvent.KEY_PRESSED, this::navigate);
        filter("");
    }

    void focus() { actionSearch.requestFocus(); }

    @FXML private void dismissPalette() { dismiss.run(); }

    void loadItems(VaultService service, Session session, Tasks tasks, Consumer<Item> open) {
        lookup = tasks;
        delay.setOnFinished(_ -> {
            String text = actionSearch.getText().strip();
            cancel = tasks.run(() -> service.list(session, text, Category.ALL).items().stream()
                    .limit(12).toList(), results -> {
                var items = results.stream().map(item -> new Action(item.title(),
                        item.type() == EntryType.LOGIN ? "Login" : "Note", () -> open.accept(item), item)).toList();
                if (items.isEmpty()) return;
                boolean moved = actionResults.getSelectionModel().getSelectedIndex() > 0;
                actionResults.getItems().addAll(0, items);
                if (!moved) {
                    actionResults.getSelectionModel().selectFirst();
                    actionResults.scrollTo(0);
                }
                actionResults.refresh();
            }, _ -> actionResults.setPlaceholder(new Label("Could not search items.")), true);
        });
        delay.playFromStart();
    }

    void close() {
        delay.stop();
        delay.setOnFinished(null);
        if (lookup != null) lookup.close();
        actionResults.getItems().clear();
    }

    private void navigate(KeyEvent event) {
        var selection = actionResults.getSelectionModel();
        switch (event.getCode()) {
            case C -> {
                Action chosen = selection.getSelectedItem();
                if (!event.isShortcutDown() || event.isAltDown() || chosen == null || chosen.item() == null
                        || chosen.item().type() != EntryType.LOGIN
                        || (!event.isShiftDown() && !actionSearch.getSelectedText().isEmpty())) return;
                event.consume();
                copy.accept(chosen.item(), event.isShiftDown());
            }
            case DOWN -> selection.selectNext();
            case UP -> selection.selectPrevious();
            case ENTER -> {
                event.consume();
                if (selection.getSelectedItem() != null) selection.getSelectedItem().open().run();
                return;
            }
            default -> { return; }
        }
        if (selection.getSelectedIndex() >= 0) actionResults.scrollTo(selection.getSelectedIndex());
        event.consume();
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toUpperCase(Locale.ROOT);
    }

    private void filter(String query) {
        delay.stop();
        cancel.run();
        String needle = normalize(query.strip());
        String[] words = needle.split("\\s+");
        actionResults.setPlaceholder(new Label("No matches"));
        actionResults.getItems().setAll(actions.stream().filter(a -> {
            String match = normalize(a.title() + " " + a.key());
            for (String word : words) if (!match.contains(word)) return false;
            return true;
        }).sorted(java.util.Comparator.comparing(a -> !normalize(a.title()).startsWith(needle))).toList());
        actionResults.getSelectionModel().selectFirst();
        actionResults.scrollTo(0);
        if (lookup != null && needle.length() <= 2048) delay.playFromStart();
    }

    private static final class ActionCell extends ListCell<Action> {
        private final Label title = new Label(), key = new Label();
        private final Region gap = new Region();
        private final HBox content = new HBox(10, title, gap, key);

        private final Label group = new Label();
        private final javafx.scene.layout.VBox block = new javafx.scene.layout.VBox(4, group, content);

        ActionCell() {
            group.getStyleClass().addAll("small", "muted", "field-label");
            content.setMinHeight(28);
            HBox.setHgrow(gap, Priority.ALWAYS);
            title.setMinWidth(0);
            key.setMinWidth(Region.USE_PREF_SIZE);
            key.getStyleClass().addAll("muted", "small");
            content.maxWidthProperty().bind(widthProperty().subtract(24));
            content.setAlignment(Pos.CENTER_LEFT);
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && !isEmpty()) getItem().open().run();
            });
        }

        @Override protected void updateItem(Action item, boolean empty) {
            super.updateItem(item, empty);
            title.setText(empty ? "" : item.title());
            key.setText(empty ? "" : item.key());
            int index = getIndex();
            boolean first = !empty && index >= 0 && (index == 0 || (index < getListView().getItems().size()
                    && getListView().getItems().get(index - 1).item() != null && item.item() == null));
            group.setManaged(first);
            group.setVisible(first);
            group.setText(!first ? "" : item.item() == null ? "Actions" : "Items");
            title.setGraphic(empty ? null : (item.item() == null ? Glyph.AUTO :
                    item.item().type() == EntryType.LOGIN ? Glyph.KEY : Glyph.PAPER).icon());
            setGraphic(empty ? null : block);
            setAccessibleText(empty ? "" : item.title());
        }
    }
}
