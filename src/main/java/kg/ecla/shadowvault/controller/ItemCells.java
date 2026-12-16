package kg.ecla.shadowvault.controller;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Item;

final class ItemCells {
    private ItemCells() {}

    static String initial(String name) {
        return name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    static void configure(TableView<Item> table, TableColumn<Item, Item> name,
                          TableColumn<Item, Category> category, TableColumn<Item, String> date) {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        name.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue()));
        name.setCellFactory(column -> new NameCell());
        category.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().category()));
        category.setCellFactory(column -> new CategoryCell());
        date.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().updated().toString()));
    }

    private static final class NameCell extends TableCell<Item, Item> {
        private final Label badge = new Label(), title = new Label(), url = new Label();
        private final HBox row;

        NameCell() {
            badge.getStyleClass().add("avatar");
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
            badge.setText(initial(item.title()));
            title.setText(item.title());
            url.setText(item.website());
            url.setManaged(!item.website().isBlank());
            setGraphic(row);
        }
    }

    private static final class CategoryCell extends TableCell<Item, Category> {
        private final Label label = new Label();

        CategoryCell() { label.getStyleClass().add("chip"); }

        @Override protected void updateItem(Category category, boolean empty) {
            super.updateItem(category, empty);
            label.setText(empty ? "" : category.name());
            setGraphic(empty ? null : label);
        }
    }
}
