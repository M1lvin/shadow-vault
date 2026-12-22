package kg.ecla.shadowvault.model;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;

/** A single editing session. Only its final layout is ever handed to DashboardStore. */
public final class DashboardDraft {
    private static final int HISTORY_LIMIT = 50;

    public enum Preset {
        CLASSIC(DashboardLayout.DEFAULT),
        FOCUS(new DashboardLayout(List.of(), List.of(RECENT), List.of(FAVORITES, ACTIONS), false)),
        SECURITY(new DashboardLayout(List.of(LOGINS, NOTES), List.of(DashboardLayout.Block.SECURITY),
                List.of(BACKUP, ACTIONS), false)),
        ORGANIZE(new DashboardLayout(List.of(STARS, NOTES, LOGINS),
                List.of(CATEGORIES, FAVORITES), List.of(RECENT, ACTIONS), true));

        private final DashboardLayout layout;
        Preset(DashboardLayout layout) { this.layout = layout; }
        public DashboardLayout layout() { return layout; }
    }

    private final Deque<DashboardLayout> undo = new ArrayDeque<>();
    private final Deque<DashboardLayout> redo = new ArrayDeque<>();
    private final DashboardLayout original;
    private DashboardLayout current;

    public DashboardDraft(DashboardLayout initial) {
        current = original = Objects.requireNonNull(initial);
    }

    public DashboardLayout current() { return current; }
    public boolean changed() { return !current.equals(original); }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void change(DashboardLayout next) {
        Objects.requireNonNull(next);
        if (current.equals(next)) return;
        if (undo.size() == HISTORY_LIMIT) undo.removeLast();
        undo.push(current);
        current = next;
        redo.clear();
    }

    public void undo() {
        if (!canUndo()) return;
        redo.push(current);
        current = undo.pop();
    }

    public void redo() {
        if (!canRedo()) return;
        undo.push(current);
        current = redo.pop();
    }
}
