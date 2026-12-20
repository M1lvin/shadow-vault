package kg.ecla.shadowvault.controller;

import java.util.Map;
import java.util.function.BiConsumer;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.MouseDragEvent;
import javafx.scene.layout.*;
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
            SECURITY, new Tile("Security Center", Glyph.SHIELD, 1),
            BACKUP, new Tile("Vault backup", Glyph.CLOUD, 6),
            ACTIONS, new Tile("Quick actions", Glyph.AUTO, 4),
            CATEGORIES, new Tile("Categories", Glyph.FOLDER, 5));

    @FXML private VBox layoutEditor, placement, counterGroup, leftSlots, rightSlots;
    @FXML private GridPane panelGroup;
    @FXML private HBox counterSlots;
    @FXML private FlowPane availableBlocks;
    @FXML private Button flipCounters, resetLayout, saveLayout, cancelLayout;
    @FXML private Label layoutCount, layoutError;
    @FXML private ScrollPane layoutScroll;
    private DashboardLayout draft;
    private final BiConsumer<DashboardLayout, Runnable> persist;
    private final Runnable dismiss;

    DashboardEditorController(DashboardLayout initial, BiConsumer<DashboardLayout, Runnable> persist, Runnable dismiss) {
        this.draft = initial;
        this.persist = persist;
        this.dismiss = dismiss;
    }

    @FXML private void initialize() {
        resetLayout.setGraphic(Glyph.RESET.icon());
        saveLayout.setGraphic(Glyph.CHECK.icon());
        draw();
    }

    void focus() { cancelLayout.requestFocus(); }

    @FXML private void reset() {
        draft = DashboardLayout.DEFAULT;
        draw();
        layoutScroll.setVvalue(0);
    }

    @FXML private void flip() {
        draft = draft.flipCounters();
        draw();
        layoutScroll.setVvalue(draft.below() ? 1 : 0);
        flipCounters.requestFocus();
    }

    private void draw() {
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
        layoutCount.setText(visible + " of " + total + " blocks visible");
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
        var group = draft.in(area);
        for (int index = 0; index < group.size(); index++) {
            pane.getChildren().add(tile(group.get(index), area, index));
        }
        if (group.isEmpty()) {
            var hint = new Label(area == COUNTERS ? "Drop a counter here" : "Drop a block here");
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
        next.setDisable(index == draft.in(area).size() - 1);
        row.getChildren().addAll(previous, next);
        if (area != COUNTERS) {
            var other = area == LEFT ? RIGHT : LEFT;
            row.getChildren().add(control("across", block, area == LEFT ? Glyph.NEXT : Glyph.BACK,
                    area == LEFT ? "Move to right column" : "Move to left column",
                    () -> move(block, other, index)));
        }
        row.getChildren().add(control("hide", block, Glyph.CROSS, "Hide", () -> {
            draft = draft.without(block);
            draw();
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
        draft = draft.place(block, area, index);
        draw();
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

    @FXML private void cancel() { dismiss.run(); }

    @FXML private void save() {
        layoutEditor.setDisable(true);
        persist.accept(draft, () -> {
            layoutEditor.setDisable(false);
            layoutError.setText("Could not save the layout on this device. Try again or cancel.");
            layoutError.setVisible(true);
            layoutError.setManaged(true);
            saveLayout.requestFocus();
        });
    }
}
