package kg.ecla.shadowvault.controller;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Priority;
import kg.ecla.shadowvault.model.CategoryStyle;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.model.Item;

final class ItemCells {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

    private ItemCells() {}

    static String initial(String name) {
        return name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
    }

    static void itemBadge(Label label, String title, boolean note) {
        label.getStyleClass().setAll("label", "avatar", "item-mark",
                "tone-" + (1 + Math.floorMod(title.hashCode(), 6)));
        Glyph symbol = symbolFor(title, note);
        label.setText(symbol == null ? initial(title) : "");
        label.setGraphic(symbol == null ? null : symbol.icon());
    }

    // Only local title words are used. Never request favicons from a saved site.
    private static Glyph symbolFor(String title, boolean note) {
        for (String word : title.toLowerCase(Locale.ROOT).split("[^a-z]+")) {
            Glyph symbol = switch (word) {
                case "mail", "email", "gmail", "inbox", "outlook" -> Glyph.MAIL;
                case "university", "campus", "school", "college" -> Glyph.STUDY;
                case "travel", "flight", "trip", "flights" -> Glyph.TRAVEL;
                case "music", "audio" -> Glyph.MUSIC;
                case "cloud", "drive", "storage" -> Glyph.CLOUD;
                case "read", "reading", "book", "books", "library" -> Glyph.BOOK;
                case "map", "maps", "trail", "hiking" -> Glyph.MOUNTAIN;
                case "design", "studio", "archive", "board" -> Glyph.LAYERS;
                case "bank", "wallet", "card" -> Glyph.CARD;
                case "code", "developer", "git", "github" -> Glyph.CODE;
                default -> null;
            };
            if (symbol != null) return symbol;
        }
        return note ? Glyph.PAPER : null;
    }

    static String tone(Category category) {
        return "tone-" + (category.id() == null ? 0 : 1 + Math.floorMod(category.id() - 1, 6));
    }

    static void categoryMark(Label label, Category category, CategoryStyle style) {
        var symbol = style.symbol() != CategoryStyle.Symbol.AUTO ? Glyph.valueOf(style.symbol().name())
                : switch (category.name().toLowerCase(Locale.ROOT)) {
            case "personal" -> Glyph.PERSON;
            case "work" -> Glyph.WORK;
            case "education" -> Glyph.STUDY;
            default -> Glyph.FOLDER;
        };
        label.getStyleClass().setAll("label", "category-mark", tone(category, style));
        label.setGraphic(symbol.icon());
    }

    private static String tone(Category category, CategoryStyle style) {
        return style.tone() == 0 ? tone(category) : "tone-" + style.tone();
    }

    static void tag(Label label, Category category, CategoryStyle style) {
        label.getStyleClass().setAll("label", "chip", "category-tag", tone(category, style));
        if (label.getGraphic() == null) {
            var dot = new Region();
            dot.getStyleClass().add("tag-dot");
            label.setGraphic(dot);
        }
        label.setText(category.name());
    }

    static void star(Button button, boolean selected) {
        button.getStyleClass().setAll("button", "ghost", "star-button");
        if (selected) button.getStyleClass().add("starred");
        if (button.getGraphic() == null) button.setGraphic(Glyph.STAR.icon());
        String action = selected ? "Remove from favorites" : "Add to favorites";
        button.setAccessibleText(action);
        button.setTooltip(new Tooltip(action));
    }

    static void configure(VaultController vault, TableView<Item> table, TableColumn<Item, Item> name,
                          TableColumn<Item, Category> category, TableColumn<Item, Item> date) {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        name.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue()));
        category.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().category()));
        category.setCellFactory(column -> new CategoryCell(vault));
        date.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue()));
        date.setCellFactory(_ -> new TableCell<>() {
            private final Tooltip dates = new Tooltip();

            @Override protected void updateItem(Item item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(DATE.format(item.updated()));
                dates.setText("Created  " + item.created() + "\nUpdated  " + item.updated());
                setTooltip(dates);
            }
        });
    }

    static void websites(VaultController vault, TableColumn<Item, Item> name, boolean show) {
        name.setCellFactory(column -> new NameCell(vault, show));
    }

    static HBox copyButtons(VaultController vault, java.util.function.Supplier<Item> item) {
        var actions = new HBox(2);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        actions.getStyleClass().add("copy-actions");
        for (boolean login : new boolean[]{true, false}) {
            var button = new Button("", (login ? Glyph.PERSON : Glyph.KEY).icon());
            button.getStyleClass().addAll("ghost", login ? "copy-login" : "copy-password");
            button.setAccessibleText(login ? "Copy login" : "Copy password");
            button.setTooltip(new Tooltip(button.getAccessibleText() + (login ? "  ·  Ctrl+Shift+C" : "  ·  Ctrl+C")));
            button.setFocusTraversable(false);
            button.setOnAction(_ -> vault.quickCopy(item.get(), login));
            actions.getChildren().add(button);
        }
        actions.managedProperty().bind(actions.visibleProperty());
        return actions;
    }

    private static final class NameCell extends TableCell<Item, Item> {
        private final Label badge = new Label(), title = new Label(), url = new Label();
        private final HBox row;
        private final boolean showWebsites;
        private Runnable cancelLogin = () -> {};

        private final VaultController vault;
        private final Button star = new Button();

        NameCell(VaultController vault, boolean showWebsites) {
            this.vault = vault;
            this.showWebsites = showWebsites;
            star.setFocusTraversable(false);
            star.setOnAction(_ -> {
                if (getItem() != null) vault.toggleFavorite(getItem().id());
            });
            title.getStyleClass().add("field-label");
            url.getStyleClass().addAll("small", "muted", "login-caption");
            VBox text = new VBox(1, title, url);
            text.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            var copy = copyButtons(vault, this::getItem);
            var hover = tableRowProperty().flatMap(TableRow::hoverProperty);
            var focused = tableViewProperty().flatMap(TableView::focusedProperty);
            var selected = tableRowProperty().flatMap(TableRow::selectedProperty);
            copy.visibleProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() ->
                    getItem() != null && getItem().type() == EntryType.LOGIN
                            && (Boolean.TRUE.equals(hover.getValue()) || Boolean.TRUE.equals(focused.getValue())
                            && Boolean.TRUE.equals(selected.getValue())), itemProperty(), hover, focused, selected));
            row = new HBox(6, badge, text, copy, star);
            row.setPrefWidth(Double.MAX_VALUE);
            row.setAlignment(Pos.CENTER_LEFT);
            row.maxWidthProperty().bind(widthProperty().subtract(24));
        }

        @Override protected void updateItem(Item item, boolean empty) {
            super.updateItem(item, empty);
            cancelLogin.run();
            cancelLogin = () -> {};
            url.setText("");
            if (empty || item == null) {
                badge.setText("");
                title.setText("");
                url.setText("");
                setGraphic(null);
                return;
            }
            boolean note = item.type() == EntryType.NOTE;
            itemBadge(badge, item.title(), note);
            star(star, vault.favorite(item.id()));
            title.setText(item.title());
            if (note) {
                url.setText("Secure note");
            } else {
                url.setText("Login");
                cancelLogin = vault.loginLabel(item, login -> {
                    if (getItem() == item && !isEmpty()) {
                        String website = showWebsites && !item.website().isBlank() ? "  ·  " + item.website() : "";
                        url.setText((login.isBlank() ? "Login" : login) + website);
                    }
                });
            }
            setGraphic(row);
        }
    }

    private static final class CategoryCell extends TableCell<Item, Category> {
        private final Label label = new Label();
        private final HBox row = new HBox(label);

        private final VaultController vault;

        CategoryCell(VaultController vault) {
            this.vault = vault;
            row.setAlignment(Pos.CENTER_LEFT);
            row.maxWidthProperty().bind(widthProperty().subtract(24));
            label.setMinWidth(0);
        }

        @Override protected void updateItem(Category category, boolean empty) {
            super.updateItem(category, empty);
            if (empty || category == null) {
                label.setText("");
                setGraphic(null);
                return;
            }
            tag(label, category, vault.style(category));
            setGraphic(row);
        }
    }
}
