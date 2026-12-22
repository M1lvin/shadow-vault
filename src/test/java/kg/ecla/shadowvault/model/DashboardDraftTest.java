package kg.ecla.shadowvault.model;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import kg.ecla.shadowvault.model.DashboardDraft.Preset;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;
import static org.junit.jupiter.api.Assertions.*;

class DashboardDraftTest {
    @Test void presetsAreDistinctAndEditsAreReversible() {
        var layouts = new HashSet<DashboardLayout>();
        for (var template : Preset.values()) assertTrue(layouts.add(template.layout()));
        var draft = new DashboardDraft(Preset.FOCUS.layout());
        draft.change(Preset.FOCUS.layout());
        assertFalse(draft.canUndo());
        assertFalse(draft.changed());
        draft.change(Preset.SECURITY.layout());
        draft.change(Preset.SECURITY.layout().without(BACKUP));
        draft.undo();
        assertEquals(Preset.SECURITY.layout(), draft.current());
        draft.undo();
        assertFalse(draft.changed());
        draft.redo();
        assertTrue(draft.canRedo());
        draft.change(draft.current());
        assertTrue(draft.canRedo());
        draft.change(Preset.ORGANIZE.layout());
        assertFalse(draft.canRedo());
        draft.redo();
        assertEquals(Preset.ORGANIZE.layout(), draft.current());
    }

    @Test void historyIsBoundedAndLocalToOneEditor() {
        var draft = new DashboardDraft(DashboardLayout.DEFAULT);
        for (int i = 0; i < 70; i++) draft.change(draft.current().flipCounters());
        for (int i = 0; i < 50; i++) {
            assertTrue(draft.canUndo());
            draft.undo();
        }
        assertFalse(draft.canUndo());
        assertTrue(draft.canRedo());
        var fresh = new DashboardDraft(draft.current());
        assertFalse(fresh.canUndo());
        assertFalse(fresh.canRedo());
    }
}
