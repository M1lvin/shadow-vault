package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.CategoryStyle;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.model.Item;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LibraryStoreTest {
    @TempDir Path profile;

    @Test void restartRetainsMetadataAndDeletePreventsIdReuse() throws Exception {
        Path file = profile.resolve("local");
        var store = new LibraryStore(file);
        var date = LocalDate.of(2026, 1, 1);
        var category = new Category(7, "Example category");
        var style = new CategoryStyle(2, CategoryStyle.Symbol.HEART);
        var first = new Item(UUID.randomUUID(), EntryType.LOGIN, "Sample A", "", category, date, date);
        var second = new Item(UUID.randomUUID(), EntryType.NOTE, "Sample B", "", category, date, date);
        store.favorite(first.id(), true);
        store.category(7, style);
        store.reorder(List.of(7, 1));
        store.changed(second.id(), false);
        store.changed(first.id(), false);
        store.backedUp(date);
        assertFalse(Files.readString(file).contains("Sample"));
        assertFalse(Files.readString(file).contains(category.name()));

        var reopened = new LibraryStore(file);
        reopened.load();
        assertEquals(store.current(), reopened.current());
        assertEquals(style, reopened.current().style(new Category(7, "Renamed")));
        assertEquals(first, List.of(second, first).stream().min(reopened.current().byUpdate()).orElseThrow());
        reopened.changed(first.id(), true);
        reopened.category(7, null);
        reopened.load();
        assertTrue(reopened.current().stars().isEmpty());
        assertEquals(List.of(1), reopened.current().order());
        assertEquals(CategoryStyle.DEFAULT, reopened.current().style(category));
        assertEquals(List.of(second.id()), reopened.current().recent());
        reopened.restored();
        reopened.load();
        assertNull(reopened.current().backup());
        assertTrue(reopened.current().recent().isEmpty());
    }

    @Test void unreadableMetadataIsNotOverwrittenByTheNextVaultChange() throws Exception {
        Path file = profile.resolve("local");
        var store = new LibraryStore(file);
        var pinned = UUID.randomUUID();
        String malformed = "stars=" + pinned + "\nstyle.3=12,UNKNOWN";
        Files.writeString(file, malformed);
        store.load();
        store.changed(UUID.randomUUID(), false);
        store.backedUp(LocalDate.now());
        assertTrue(store.unavailable());
        assertThrows(IOException.class, () -> store.favorite(UUID.randomUUID(), true));
        assertEquals(malformed, Files.readString(file));
        Files.writeString(file, "stars=" + pinned);
        store.load();
        assertFalse(store.unavailable());
        assertTrue(store.current().stars().contains(pinned));
        store.favorite(pinned, false);
        store.load();
        assertTrue(store.current().stars().isEmpty());
    }

    @Test void invalidFileAndFailedWriteDoNotClaimSuccess() throws Exception {
        Path file = profile.resolve("local");
        var store = new LibraryStore(file);
        Files.writeString(file, "style.3=12,UNKNOWN");
        store.load();
        assertTrue(store.unavailable());
        assertTrue(store.current().styles().isEmpty());
        var blocked = new LibraryStore(Files.createDirectory(profile.resolve("folder")));
        assertThrows(IOException.class, () -> blocked.favorite(UUID.randomUUID(), true));
        assertTrue(blocked.current().stars().isEmpty());
        blocked.category(1, new CategoryStyle(4, CategoryStyle.Symbol.STUDY));
        assertTrue(blocked.unavailable());
    }
}
