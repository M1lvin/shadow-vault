package kg.ecla.shadowvault.controller;

import java.util.function.Consumer;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import kg.ecla.shadowvault.service.WorkspaceStore.Layout;

/** Keep the preferred widths when the window temporarily shrinks. */
final class WorkspacePanels {
    private final Region shell, sidebar, inspector;
    private final Consumer<Layout> save;
    private Layout layout;

    WorkspacePanels(Region shell, Region sidebar, Region inspector, Region sidebarGrip, Region detailGrip,
                    Layout initial, Consumer<Layout> save) {
        this.shell = shell;
        this.sidebar = sidebar;
        this.inspector = inspector;
        this.save = save;
        layout = initial;
        install(sidebarGrip, true);
        install(detailGrip, false);
        shell.widthProperty().addListener(_ -> resize());
        resize();
    }

    boolean collapsed() { return layout.collapsed(); }

    void toggle() {
        layout = new Layout(layout.sidebar(), layout.details(), !collapsed());
        resize();
        save.accept(layout);
    }

    private int maxSidebar() { return (int) Math.max(206, shell.getWidth() - 800); }
    private int maxDetails() { return (int) Math.max(320, shell.getWidth() - sidebar.getPrefWidth() - 430); }

    private void resize() {
        sidebar.setPrefWidth(collapsed() ? 70 : Math.min(layout.sidebar(), maxSidebar()));
        inspector.setPrefWidth(Math.min(layout.details(), maxDetails()));
    }

    private void change(boolean left, int width) {
        layout = left ? new Layout(Math.min(width, maxSidebar()), layout.details(), collapsed())
                : new Layout(layout.sidebar(), Math.min(width, maxDetails()), collapsed());
        resize();
    }

    private void install(Region grip, boolean left) {
        var panel = left ? sidebar : inspector;
        int sign = left ? 1 : -1;
        int reset = left ? Layout.DEFAULT.sidebar() : Layout.DEFAULT.details();
        Tooltip.install(grip, new Tooltip("Drag or use arrow keys to resize. Double-click to reset."));
        grip.setOnMousePressed(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            grip.requestFocus();
            if (e.getClickCount() == 2) change(left, reset);
            double origin = e.getSceneX(), width = panel.getPrefWidth();
            grip.setOnMouseDragged(d -> change(left, (int) Math.round(width + sign * (d.getSceneX() - origin))));
        });
        grip.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            grip.setOnMouseDragged(null);
            save.accept(layout);
        });
        grip.setOnKeyPressed(e -> {
            int delta = switch (e.getCode()) {
                case LEFT -> -12;
                case RIGHT -> 12;
                default -> 0;
            };
            if (e.getCode() == KeyCode.HOME) change(left, reset);
            else if (delta != 0) change(left, (int) panel.getPrefWidth() + sign * delta);
            else return;
            e.consume();
            save.accept(layout);
        });
    }
}
