package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseDragEvent;
import javafx.scene.shape.Rectangle;
import javafx.scene.layout.*;
import kg.ecla.shadowvault.model.DashboardDraft;
import kg.ecla.shadowvault.model.DashboardDraft.Preset;
import kg.ecla.shadowvault.model.DashboardLayout;
import kg.ecla.shadowvault.model.DashboardLayout.Area;
import kg.ecla.shadowvault.model.DashboardLayout.Block;
import static kg.ecla.shadowvault.model.DashboardLayout.Area.*;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;

/** Work on an immutable draft. No vault content or system clipboard is needed to move a block. */
final class DashboardEditorController {
    private record Tile(String title, Glyph icon, int tone) {}
    private static final Map<Block, Tile> TILES = Map.of(
            LOGINS, new Tile("Logins", Glyph.KEY, 1),
            NOTES, new Tile("Secure notes", Glyph.PAPER, 4),
            STARS, new Tile("Favorites", Glyph.STAR, 3),
            FAVORITES, new Tile("Favorites", Glyph.STAR, 3),
            RECENT, new Tile("Recently updated", Glyph.CLOCK, 2),
            SECURITY, new Tile("Security center", Glyph.SHIELD, 1),
            BACKUP, new Tile("Vault backup", Glyph.CLOUD, 6),
            ACTIONS, new Tile("Quick actions", Glyph.AUTO, 4),
            CATEGORIES, new Tile("Categories", Glyph.FOLDER, 5));

    @FXML private VBox layoutEditor, placement, counterGroup, leftSlots, rightSlots;
    @FXML private GridPane panelGroup;
    @FXML private HBox counterSlots, presets, layoutHeader;
    @FXML private FlowPane availableBlocks;
    @FXML private Button flipCounters, resetLayout, saveLayout, cancelLayout;
    @FXML private Label layoutCount, layoutError;
    @FXML private Button undoLayout, redoLayout, previewLayout;
    @FXML private ScrollPane layoutScroll, layoutPreview;
    private final DashboardDraft history;
    private final BiFunction<DashboardLayout, ScrollPane, Runnable> showPreview;
    private Runnable leavePreview;
    private final BiConsumer<DashboardLayout, Runnable> persist;
    private final Runnable dismiss;

    DashboardEditorController(DashboardLayout initial, BiFunction<DashboardLayout, ScrollPane, Runnable> showPreview,
                              BiConsumer<DashboardLayout, Runnable> persist, Runnable dismiss) {
        history = new DashboardDraft(initial);
        this.showPreview = showPreview;
        this.persist = persist;
        this.dismiss = dismiss;
    }

    @FXML private void initialize() {
        resetLayout.setGraphic(Glyph.RESET.icon());
        saveLayout.setGraphic(Glyph.CHECK.icon());
        previewLayout.setGraphic(Glyph.EYE.icon());
        undoLayout.setGraphic(Glyph.UNDO.icon());
        redoLayout.setGraphic(Glyph.REDO.icon());
        undoLayout.setTooltip(new Tooltip("Undo (Ctrl+Z)"));
        redoLayout.setTooltip(new Tooltip("Redo (Ctrl+Y)"));
        for (Preset preset : Preset.values()) presets.getChildren().add(presetButton(preset));
        layoutEditor.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        draw();
    }

    void focus() { cancelLayout.requestFocus(); }

    @FXML private void reset() {
        change(DashboardLayout.DEFAULT);
        layoutScroll.setVvalue(0);
    }

    @FXML private void flip() {
        change(history.current().flipCounters());
        layoutScroll.setVvalue(history.current().below() ? 1 : 0);
        flipCounters.requestFocus();
    }

    private Button presetButton(Preset preset) {
        String title = Appearance.label(preset);
        String hint = switch (preset) {
            case CLASSIC -> "Daily overview";
            case FOCUS -> "Recent & starred";
            case SECURITY -> "Audit & backup";
            case ORGANIZE -> "Categories first";
        };
        var labels = new VBox(2, new Label(title), new Label(hint));
        labels.getChildren().getFirst().getStyleClass().add("field-label");
        labels.getChildren().getLast().getStyleClass().addAll("muted", "small");
        var graphic = new HBox(11, miniature(preset.layout()), labels);
        graphic.setAlignment(Pos.CENTER_LEFT);
        var button = new Button("", graphic);
        button.setAccessibleText(title + " layout, " + hint);
        button.setId("preset" + preset);
        button.setUserData(preset);
        button.getStyleClass().add("layout-preset");
        button.setMinWidth(0);
        button.setPrefWidth(190);
        button.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(button, Priority.ALWAYS);
        button.setOnAction(_ -> {
            change(preset.layout());
            layoutScroll.setVvalue(0);
        });
        return button;
    }

    // The thumbnail follows the same block order as the full board.
    private static Pane miniature(DashboardLayout layout) {
        var graphic = new Pane();
        graphic.setMinSize(48, 38);
        graphic.setMaxSize(48, 38);
        int n = layout.counters().size();
        if (n > 0) {
            double step = 50.0 / n;
            for (int i = 0; i < n; i++)
                bar(graphic, i * step, layout.below() ? 31 : 0, step - 2, 7, layout.counters().get(i));
        }
        double y = n == 0 || layout.below() ? 0 : 10;
        double height = n == 0 ? 38 : 28;
        miniColumn(graphic, layout.left(), 0, y, height);
        miniColumn(graphic, layout.right(), 25, y, height);
        return graphic;
    }

    private static void miniColumn(Pane graphic, List<Block> items, double x, double y, double height) {
        if (items.isEmpty()) return;
        double step = (height + 2) / items.size();
        for (int i = 0; i < items.size(); i++) bar(graphic, x, y + step * i, 23, step - 2, items.get(i));
    }

    private static void bar(Pane graphic, double x, double y, double width, double height, Block block) {
        var shape = new Rectangle(x, y, width, height);
        shape.setArcHeight(4);
        shape.setArcWidth(4);
        shape.getStyleClass().addAll("mini-block", "tone-" + TILES.get(block).tone());
        graphic.getChildren().add(shape);
    }

    private void shortcut(KeyEvent event) {
        if (layoutEditor.isDisabled()) return;
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            if (leavePreview == null) cancel();
            else preview();
        } else if (leavePreview == null && event.isShortcutDown() && !event.isAltDown()) {
            if (event.getCode() == KeyCode.Z) {
                event.consume();
                if (event.isShiftDown()) redo();
                else undo();
            } else if (event.getCode() == KeyCode.Y) {
                event.consume();
                redo();
            }
        }
    }

    private void change(DashboardLayout value) {
        history.change(value);
        draw();
    }

    @FXML private void undo() {
        history.undo();
        draw();
        if (undoLayout.isDisabled()) redoLayout.requestFocus();
    }

    @FXML private void redo() {
        history.redo();
        draw();
        if (redoLayout.isDisabled()) undoLayout.requestFocus();
    }

    private void draw() {
        var draft = history.current();
        layoutError.setVisible(false);
        layoutError.setManaged(false);
        undoLayout.setDisable(!history.canUndo());
        redoLayout.setDisable(!history.canRedo());
        for (Node card : presets.getChildren()) {
            var preset = (Preset) card.getUserData();
            card.getStyleClass().remove("chosen");
            boolean selected = preset.layout().equals(draft);
            if (selected) card.getStyleClass().add("chosen");
            card.setAccessibleHelp(selected ? "Current layout" : "Apply this layout to your draft");
        }
        placement.getChildren().setAll(draft.below() ? panelGroup : counterGroup,
                draft.below() ? counterGroup : panelGroup);
        flipCounters.setText(draft.below() ? "Move to top" : "Move to bottom");
        flipCounters.setGraphic((draft.below() ? Glyph.UP : Glyph.DOWN).icon());
        lane(counterSlots, COUNTERS);
        lane(leftSlots, LEFT);
        lane(rightSlots, RIGHT);
        availableBlocks.getChildren().clear();
        for (Block block : Block.values()) {
            if (draft.contains(block)) continue;
            var tile = TILES.get(block);
            var add = new Button(name(block), Glyph.PLUS.icon());
            add.setId("addBlock" + block);
            add.setAccessibleText("Add " + name(block));
            add.getStyleClass().addAll("add-block", "tone-" + tile.tone());
            add.setOnAction(_ -> {
                Area area = block.counter() ? COUNTERS : draft.left().size() <= draft.right().size() ? LEFT : RIGHT;
                move(block, area, draft.in(area).size());
            });
            draggable(add, block);
            availableBlocks.getChildren().add(add);
        }
        int total = Block.values().length;
        int visible = total - availableBlocks.getChildren().size();
        layoutCount.setText(visible + " of " + total + " blocks visible" + (history.changed() ? "  ·  Unsaved" : ""));
        if (visible == total) {
            var hint = new Label("All blocks are on your dashboard.");
            hint.getStyleClass().add("muted");
            availableBlocks.getChildren().add(hint);
        }
    }

    private static String name(Block block) {
        return TILES.get(block).title() + (block.counter() ? " count" : "");
    }

    private void lane(Pane pane, Area area) {
        pane.getStyleClass().remove("drop-here");
        pane.getChildren().clear();
        var group = history.current().in(area);
        for (int index = 0; index < group.size(); index++) {
            pane.getChildren().add(tile(group.get(index), area, index));
        }
        if (group.isEmpty()) {
            var hint = new Label(area == COUNTERS ? "Drop a shortcut here" : "Drop a block here");
            hint.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(hint, Priority.ALWAYS);
            hint.getStyleClass().addAll("muted", "drop-hint");
            pane.getChildren().add(hint);
        }
        dropZone(pane, area, group.size());
    }

    private HBox tile(Block block, Area area, int index) {
        var tile = TILES.get(block);
        var row = new HBox(4);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setId("block" + block);
        row.getStyleClass().addAll("layout-tile", "tone-" + tile.tone());
        var grip = Glyph.GRIP.icon();
        grip.getStyleClass().add("grip");
        var badge = new StackPane(tile.icon().icon());
        badge.getStyleClass().add("layout-badge");
        var title = new Label(tile.title());
        title.getStyleClass().add("tile-title");
        title.setMaxWidth(Double.MAX_VALUE);
        title.setMinWidth(0);
        HBox.setHgrow(title, Priority.ALWAYS);
        row.getChildren().addAll(grip, badge, title);
        if (area == COUNTERS) {
            HBox.setHgrow(row, Priority.ALWAYS);
            row.setPrefWidth(240);
            row.setMinWidth(0);
        }
        var previous = control("earlier", block, block.counter() ? Glyph.BACK : Glyph.UP,
                block.counter() ? "Move left" : "Move up", () -> move(block, area, index - 1));
        previous.setDisable(index == 0);
        var next = control("later", block, block.counter() ? Glyph.NEXT : Glyph.DOWN,
                block.counter() ? "Move right" : "Move down", () -> move(block, area, index + 1));
        next.setDisable(index == history.current().in(area).size() - 1);
        row.getChildren().addAll(previous, next);
        if (area != COUNTERS) {
            var other = area == LEFT ? RIGHT : LEFT;
            row.getChildren().add(control("across", block, area == LEFT ? Glyph.NEXT : Glyph.BACK,
                    area == LEFT ? "Move to right column" : "Move to left column",
                    () -> move(block, other, index)));
        }
        row.getChildren().add(control("hide", block, Glyph.CROSS, "Hide", () -> {
            change(history.current().without(block));
            focusControl("addBlock" + block);
        }));
        draggable(row, block);
        dropZone(row, area, index);
        return row;
    }

    private static Button control(String id, Block block, Glyph glyph, String action, Runnable run) {
        var button = new Button("", glyph.icon());
        button.setId(id + block);
        button.setAccessibleText(action + " · " + name(block));
        button.setTooltip(new Tooltip(button.getAccessibleText()));
        button.getStyleClass().add("tile-action");
        if (glyph == Glyph.CROSS) button.getStyleClass().add("hide-block");
        button.setOnAction(_ -> run.run());
        return button;
    }

    private void move(Block block, Area area, int index) {
        Node focused = layoutEditor.getScene().getFocusOwner();
        String id = focused == null ? null : focused.getId();
        change(history.current().place(block, area, index));
        if (id != null && id.endsWith(block.name()) && !id.startsWith("addBlock") && focusControl(id)) return;
        if (!focusControl("earlier" + block) && !focusControl("later" + block)
                && !focusControl("across" + block)) saveLayout.requestFocus();
    }

    private boolean focusControl(String id) {
        Node control = layoutEditor.lookup("#" + id);
        if (control == null || control.isDisabled()) return false;
        control.requestFocus();
        return true;
    }

    private static void draggable(Node source, Block block) {
        source.setUserData(block);
        source.setOnDragDetected(event -> {
            if (!event.isPrimaryButtonDown()) return;
            if (source instanceof Button add) add.disarm();
            source.startFullDrag();
            source.getStyleClass().add("moving-block");
            event.consume();
        });
        source.setOnMouseReleased(_ -> source.getStyleClass().remove("moving-block"));
    }

    private static Block source(MouseDragEvent event, Area area) {
        if (event.getGestureSource() instanceof Node source && source.getUserData() instanceof Block block
                && block.counter() == (area == COUNTERS)) return block;
        return null;
    }

    private void dropZone(Pane target, Area area, int index) {
        target.setOnMouseDragEntered(event -> {
            if (event.getGestureSource() != target && source(event, area) != null)
                target.getStyleClass().add("drop-here");
        });
        target.setOnMouseDragExited(_ -> target.getStyleClass().remove("drop-here"));
        target.setOnMouseDragReleased(event -> {
            target.getStyleClass().remove("drop-here");
            Block block = source(event, area);
            if (block != null && event.getGestureSource() != target) move(block, area, index);
            event.consume();
        });
    }

    private static void visible(Node node, boolean show) {
        node.setManaged(show);
        node.setVisible(show);
    }

    @FXML private void preview() {
        boolean opening = leavePreview == null;
        if (opening) {
            leavePreview = showPreview.apply(history.current(), layoutPreview);
        } else {
            leavePreview.run();
            leavePreview = null;
        }
        visible(layoutHeader, !opening);
        visible(layoutScroll, !opening);
        visible(layoutPreview, opening);
        visible(layoutError, false);
        previewLayout.setText(opening ? "Back to editor" : "Preview");
        previewLayout.setGraphic((opening ? Glyph.BACK : Glyph.EYE).icon());
        if (opening) {
            layoutEditor.getStyleClass().add("previewing");
            layoutCount.setText("Preview only  ·  Actions disabled");
        } else {
            layoutEditor.getStyleClass().remove("previewing");
            draw();
        }
        previewLayout.requestFocus();
    }

    @FXML private void cancel() {
        if (leavePreview != null) leavePreview.run();
        dismiss.run();
    }

    @FXML private void save() {
        if (leavePreview != null) preview();
        layoutEditor.setDisable(true);
        persist.accept(history.current(), () -> {
            layoutEditor.setDisable(false);
            layoutError.setText("Could not save the layout on this device. Try again or cancel.");
            layoutError.setVisible(true);
            layoutError.setManaged(true);
            saveLayout.requestFocus();
        });
    }
}
