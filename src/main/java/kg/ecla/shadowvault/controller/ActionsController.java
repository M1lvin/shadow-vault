package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.Locale;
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

    @FXML private void close() { dismiss.run(); }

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

    private void filter(String query) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        actionResults.getItems().setAll(actions.stream()
                .filter(a -> a.title().toLowerCase(Locale.ROOT).contains(needle)).toList());
        actionResults.getSelectionModel().selectFirst();
        actionResults.scrollTo(0);
    }

    private static final class ActionCell extends ListCell<Action> {
        private final Label title = new Label(), key = new Label();
        private final Region gap = new Region();
        private final HBox content = new HBox(10, title, gap, key);

        ActionCell() {
            HBox.setHgrow(gap, Priority.ALWAYS);
            content.setAlignment(Pos.CENTER_LEFT);
            key.getStyleClass().addAll("muted", "small");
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
