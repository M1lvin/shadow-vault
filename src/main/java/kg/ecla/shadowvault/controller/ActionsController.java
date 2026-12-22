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
    record Action(String title, String key, Runnable open) {
        @Override public String toString() { return title; }
    }

    @FXML private TextField actionSearch;
    @FXML private ListView<Action> actionResults;
    private final List<Action> actions;
    private final Runnable dismiss;
    private final PauseTransition delay = new PauseTransition(Duration.millis(150));
    private Tasks lookup;
    private Runnable cancel = () -> {};

    ActionsController(List<Action> actions, Runnable dismiss) {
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
                for (var item : results) actionResults.getItems().add(new Action(item.title(),
                        item.type() == EntryType.LOGIN ? "Login" : "Note", () -> open.accept(item)));
                if (actionResults.getSelectionModel().isEmpty()) actionResults.getSelectionModel().selectFirst();
            }, _ -> actionResults.setPlaceholder(new Label("Could not search items.")), true);
        });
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
        if (lookup != null && !needle.isBlank() && needle.length() <= 2048) delay.playFromStart();
    }

    private static final class ActionCell extends ListCell<Action> {
        private final Label title = new Label(), key = new Label();
        private final Region gap = new Region();
        private final HBox content = new HBox(10, title, gap, key);

        ActionCell() {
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
            setGraphic(empty ? null : content);
            setAccessibleText(empty ? "" : item.title());
        }
    }
}
