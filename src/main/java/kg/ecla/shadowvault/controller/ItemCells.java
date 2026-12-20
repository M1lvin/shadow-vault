package kg.ecla.shadowvault.controller;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.model.Item;
import javafx.scene.shape.SVGPath;

final class ItemCells {
    private ItemCells() {}

    static String initial(String name) {
        return name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    static void configure(TableView<Item> table, TableColumn<Item, Item> name,
                          TableColumn<Item, Category> category, TableColumn<Item, String> date) {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        name.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue()));
        name.setCellFactory(column -> new NameCell(true));
        category.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().category()));
        category.setCellFactory(column -> new CategoryCell());
        date.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().updated().toString()));
    }

    static void websites(TableColumn<Item, Item> name, boolean show) {
        name.setCellFactory(column -> new NameCell(show));
    }

    private static final class NameCell extends TableCell<Item, Item> {
        private final Label badge = new Label(), title = new Label(), url = new Label();
        private final SVGPath paper = new SVGPath();
        private final HBox row;

        private final boolean showWebsites;

        NameCell(boolean showWebsites) {
            this.showWebsites = showWebsites;
            badge.getStyleClass().add("avatar");
            paper.setContent("M1 1 H11 L16 6 V19 H1 Z M10 1 V7 H16 M5 11 H12 M5 15 H10");
            paper.getStyleClass().addAll("icon", "paper-icon");
            title.getStyleClass().add("field-label");
            url.getStyleClass().addAll("small", "muted");
            VBox text = new VBox(1, title, url);
            text.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
            row = new HBox(10, badge, text);
            row.setAlignment(Pos.CENTER_LEFT);
            row.maxWidthProperty().bind(widthProperty().subtract(24));
        }

        @Override protected void updateItem(Item item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                badge.setText("");
                title.setText("");
                url.setText("");
                setGraphic(null);
                return;
            }
            boolean note = item.type() == EntryType.NOTE;
            badge.setText(note ? "" : initial(item.title()));
            badge.setGraphic(note ? paper : null);
            badge.getStyleClass().setAll("label", "avatar", note ? "paper" : "login-badge");
            title.setText(item.title());
            url.setText(note ? "Secure note" : !showWebsites || item.website().isBlank() ? "Login" : item.website());
            setGraphic(row);
        }
    }

    private static final class CategoryCell extends TableCell<Item, Category> {
        private final Label label = new Label();

        CategoryCell() {
            label.getStyleClass().add("chip");
            label.maxWidthProperty().bind(widthProperty().subtract(24));
        }

        @Override protected void updateItem(Category category, boolean empty) {
            super.updateItem(category, empty);
            label.setText(empty ? "" : category.name());
            setGraphic(empty ? null : label);
        }
    }
}
