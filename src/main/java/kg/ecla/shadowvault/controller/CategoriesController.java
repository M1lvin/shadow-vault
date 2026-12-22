package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.CategorySummary;
import kg.ecla.shadowvault.model.CategoryStyle;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.VaultService;

final class CategoriesController {
    @FXML private TableView<CategorySummary> categoryTable;
    @FXML private TableColumn<CategorySummary, CategorySummary> groupColumn;
    @FXML private TableColumn<CategorySummary, Integer> countColumn;
    @FXML private VBox categoryDetails;
    @FXML private Label categoryBadge, categoryCount, categoryStatus, groupName, groupDescription, loginCount, noteCount;
    @FXML private Button newCategory;

    private final VaultController vault;
    private final VaultService service;
    private final Session session;
    private final Tasks tasks;

    CategoriesController(VaultController vault, VaultService service, Session session, Tasks tasks) {
        this.vault = vault;
        this.service = service;
        this.session = session;
        this.tasks = tasks;
    }

    @FXML private void initialize() {
        categoryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        groupColumn.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue()));
        groupColumn.setCellFactory(column -> new GroupCell());
        countColumn.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().total()));
        categoryTable.getSelectionModel().selectedItemProperty().addListener((_, _, row) -> display(row));
        categoryTable.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && selected() != null) edit();
        });
        display(null);
    }

    boolean isLoading() { return categoryTable.isDisabled(); }

    void loading() {
        categoryStatus.setText("Loading categories…");
        categoryStatus.getStyleClass().remove("error");
        categoryTable.setDisable(true);
        newCategory.setDisable(true);
        display(null);
    }

    void failed() {
        categoryTable.setDisable(false);
        categoryStatus.getStyleClass().add("error");
        categoryStatus.setText("Could not load categories. Choose Categories to retry.");
        categoryCount.setText("Unavailable");
        categoryTable.getItems().clear();
    }

    void populate(List<CategorySummary> groups, Category preferred) {
        categoryTable.setDisable(false);
        newCategory.setDisable(false);
        var stored = groups.stream().filter(g -> g.category().id() != null).toList();
        categoryCount.setText(Integer.toString(stored.size()));
        categoryStatus.setText("Organize logins and secure notes. Deleting a category keeps all its items.");
        categoryTable.getSelectionModel().clearSelection();
        categoryTable.getItems().setAll(stored);
        if (!stored.isEmpty()) {
            var row = stored.stream().filter(g -> Objects.equals(g.category().id(), preferred.id()))
                    .findFirst().orElse(stored.getFirst());
            categoryTable.getSelectionModel().select(row);
            categoryTable.scrollTo(row);
        }
        focus();
    }

    private CategorySummary selected() { return categoryTable.getSelectionModel().getSelectedItem(); }

    boolean hasSelected(Category category) {
        var row = selected();
        return row != null && row.category().id().equals(category.id());
    }

    private void display(CategorySummary row) {
        categoryDetails.setVisible(row != null);
        categoryDetails.setManaged(row != null);
        if (row == null) return;
        ItemCells.categoryMark(categoryBadge, row.category(), vault.style(row.category()));
        groupName.setText(row.category().name());
        groupDescription.setText(row.description().isEmpty() ? "No description" : row.description());
        loginCount.setText(Integer.toString(row.total() - row.notes()));
        noteCount.setText(Integer.toString(row.notes()));
    }

    void focus() {
        if (categoryTable.getItems().isEmpty()) newCategory.requestFocus();
        else categoryTable.requestFocus();
    }

    @FXML private void back() { vault.back(); }
    @FXML private void view() { vault.showItems(false, selected().category()); }
    @FXML void create() { openEditor(null); }
    @FXML void edit() { openEditor(selected()); }

    private void openEditor(CategorySummary row) {
        var form = new CategoryForm(row);
        try {
            vault.modal(Navigator.load("category-editor", form));
            Platform.runLater(form.name::requestFocus);
        } catch (IOException e) {
            categoryStatus.setText("Could not open the category form.");
        }
    }

    private final class CategoryForm {
        @FXML private VBox form;
        @FXML private Label heading, message, stylePreview;
        @FXML private HBox toneChoices, iconChoices;
        private CategoryStyle style;
        @FXML private TextField name;
        @FXML private TextArea description;
        @FXML private Button save, cancel;
        private final CategorySummary initial;

        CategoryForm(CategorySummary initial) { this.initial = initial; }

        @FXML private void initialize() {
            Forms.clearOnEdit(Map.of("name", name, "description", description), message);
            Forms.multilineKeys(description, name, cancel, save);
            heading.setText(initial == null ? "New category" : "Edit category");
            if (initial != null) {
                name.setText(initial.category().name());
                description.setText(initial.description());
            }
            style = initial == null ? CategoryStyle.DEFAULT : vault.style(initial.category());
            for (var symbol : CategoryStyle.Symbol.values()) {
                var pick = option(iconChoices, "icon" + symbol, Appearance.label(symbol));
                pick.setGraphic(Glyph.valueOf(symbol.name()).icon());
                pick.setOnAction(_ -> {
                    style = new CategoryStyle(style.tone(), symbol);
                    updatePreview();
                });
            }
            String[] colors = {"Auto", "Mint", "Blue", "Amber", "Violet", "Rose", "Sky"};
            for (int i = 0; i < colors.length; i++) {
                int tone = i;
                var pick = option(toneChoices, "tone" + i, colors[i]);
                pick.getStyleClass().add("tone-" + i);
                pick.setOnAction(_ -> {
                    style = new CategoryStyle(tone, style.symbol());
                    updatePreview();
                });
            }
            name.textProperty().addListener(_ -> updatePreview());
            updatePreview();
        }

        private Button option(HBox row, String id, String caption) {
            var button = new Button();
            button.setId(id);
            button.setAccessibleText(caption);
            button.setTooltip(new Tooltip(caption));
            button.getStyleClass().add("style-pick");
            row.getChildren().add(button);
            return button;
        }

        private void updatePreview() {
            int sample = initial == null ? vault.nextCategoryId() : initial.category().id();
            ItemCells.categoryMark(stylePreview, new Category(sample, name.getText().strip()), style);
            for (var row : List.of(iconChoices, toneChoices)) {
                for (var node : row.getChildren()) {
                    var button = (Button) node;
                    boolean chosen = button.getId().equals("icon" + style.symbol())
                            || button.getId().equals("tone" + style.tone());
                    button.getStyleClass().remove("chosen");
                    if (chosen) button.getStyleClass().add("chosen");
                    button.setAccessibleHelp(chosen ? "Selected" : "");
                    if (row == toneChoices) button.setGraphic(chosen ? Glyph.CHECK.icon()
                            : button.getId().equals("tone0") ? Glyph.AUTO.icon() : null);
                }
            }
        }

        @FXML private void cancel() { vault.dismiss(); }

        @FXML private void save() {
            if (form.isDisabled()) return;
            Map<String, Control> fields = Map.of("name", name, "description", description);
            Forms.reset(fields, message);
            String title = name.getText();
            String text = description.getText();
            Category existing = initial == null ? null : initial.category();
            form.setDisable(true);
            save.setText("Saving…");
            CategoryStyle appearance = style;
            tasks.run(() -> {
                var saved = service.saveCategory(session, existing, title, text);
                vault.library().category(saved.id(), appearance);
                return saved;
            }, saved -> {
                vault.clearModal();
                vault.refreshCategories(saved);
            }, error -> {
                form.setDisable(false);
                save.setText("Save category");
                Forms.error(fields, message, error);
            });
        }
    }

    @FXML void delete() {
        var row = selected();
        var heading = new Label("Delete category?");
        heading.getStyleClass().add("subheading");
        var name = new Label(row.category().name());
        name.getStyleClass().add("field-label");
        name.setWrapText(true);
        String affected = row.total() == 1 ? "1 item will move" : row.total() + " items will move";
        var warning = new Label(affected + " to Uncategorized. No items will be deleted.");
        warning.setId("impact");
        warning.setWrapText(true);
        Button cancel = new Button("Cancel");
        cancel.setId("cancel");
        cancel.setCancelButton(true);
        cancel.setDefaultButton(true);
        cancel.setOnAction(e -> vault.dismiss());
        Button remove = new Button("Delete category");
        remove.setId("confirmCategoryDelete");
        remove.getStyleClass().add("danger");
        HBox actions = new HBox(10, cancel, remove);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var dialog = new VBox(16, heading, name, warning, actions);
        dialog.setMaxSize(444, Region.USE_PREF_SIZE);
        dialog.getStyleClass().add("dialog-card");
        remove.setOnAction(e -> {
            if (dialog.isDisabled()) return;
            dialog.setDisable(true);
            remove.setText("Deleting…");
            tasks.run(() -> {
                service.deleteCategory(session, row.category());
                vault.library().category(row.category().id(), null);
                return Category.ALL;
            }, choice -> {
                vault.removeCategoryPin(row.category());
                vault.clearModal();
                vault.refreshCategories(choice);
            }, error -> {
                dialog.setDisable(false);
                remove.setText("Delete category");
                warning.getStyleClass().add("error");
                warning.setText("Could not delete this category. Cancel and refresh the list.");
                remove.setDisable(true);
            });
        });
        vault.modal(dialog);
        cancel.requestFocus();
    }

    void clear() {
        categoryTable.getItems().clear();
        groupName.setText("");
        groupDescription.setText("");
    }

    private final class GroupCell extends TableCell<CategorySummary, CategorySummary> {
        private final Label mark = new Label();
        private final Label name = new Label(), description = new Label();
        private final HBox content;

        GroupCell() {
            name.getStyleClass().add("field-label");
            description.getStyleClass().addAll("muted", "small");
            var text = new VBox(2, name, description);
            text.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
            content = new HBox(12, mark, text);
            content.setAlignment(Pos.CENTER_LEFT);
            content.maxWidthProperty().bind(widthProperty().subtract(28));
        }

        @Override protected void updateItem(CategorySummary row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            ItemCells.categoryMark(mark, row.category(), vault.style(row.category()));
            name.setText(row.category().name());
            description.setText(row.description().replace('\n', ' '));
            description.setManaged(!row.description().isEmpty());
            setGraphic(content);
        }
    }
}
