package kg.ecla.shadowvault.controller;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.*;

/** One accessible button per shelf in the tile, row and collapsed layouts. */
final class ShelfGraphic extends GridPane {
    private final StackPane icon;
    private final Label name, amount;
    private final String title;

    ShelfGraphic(Button owner, Node symbol, String text, int count) {
        icon = new StackPane(symbol);
        icon.getStyleClass().add("shelf-symbol");
        icon.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        title = text;
        name = new Label(text);
        name.getStyleClass().add("shelf-title");
        name.setMinWidth(0);
        amount = new Label(Integer.toString(count));
        amount.getStyleClass().addAll("muted", "small", "nav-count");
        amount.setMinWidth(USE_PREF_SIZE);
        setHalignment(amount, javafx.geometry.HPos.RIGHT);
        getChildren().addAll(icon, name, amount);
        prefWidthProperty().bind(owner.widthProperty().subtract(20));
        maxWidthProperty().bind(prefWidthProperty());
        setMouseTransparent(true);
    }

    void arrange(boolean tiles, boolean collapsed, boolean counts) {
        setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        setHgap(tiles ? 0 : 8);
        setVgap(tiles ? 4 : 0);
        setConstraints(icon, 0, 0);
        setConstraints(amount, tiles ? 1 : 2, 0);
        setConstraints(name, tiles ? 0 : 1, tiles ? 1 : 0, tiles ? 2 : 1, 1);
        setHgrow(icon, tiles ? Priority.ALWAYS : Priority.NEVER);
        setHgrow(name, Priority.ALWAYS);
        name.setText(tiles && title.equals("Secure notes") ? "Notes" : title);
        name.setManaged(!collapsed);
        name.setVisible(!collapsed);
        amount.setManaged(!collapsed && counts);
        amount.setVisible(amount.isManaged());
    }
}
