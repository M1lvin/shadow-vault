package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import kg.ecla.shadowvault.model.DashboardLayout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static kg.ecla.shadowvault.model.DashboardLayout.Area.*;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;
import static org.junit.jupiter.api.Assertions.*;

class DashboardStoreTest {
    @TempDir Path profile;

    @Test void movesAreImmutableAndCannotDuplicateBlocksOrMixTypes() {
        var start = DashboardLayout.DEFAULT;
        var next = start.without(SECURITY).place(RECENT, RIGHT, 0).place(ACTIONS, LEFT, 0)
                .place(STARS, COUNTERS, 0).place(BACKUP, RIGHT, 0).flipCounters();
        assertEquals(List.of(FAVORITES, RECENT), start.left());
        assertEquals(List.of(ACTIONS, FAVORITES), next.left());
        assertEquals(List.of(BACKUP, RECENT), next.right());
        assertEquals(List.of(STARS, LOGINS, NOTES), next.counters());
        assertTrue(next.below());
        assertThrows(UnsupportedOperationException.class, next.left()::clear);
        assertThrows(IllegalArgumentException.class, () -> next.place(RECENT, COUNTERS, 0));
        assertThrows(IllegalArgumentException.class, () -> next.place(LOGINS, LEFT, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new DashboardLayout(List.of(), List.of(RECENT), List.of(RECENT), false));
    }

    @Test void supportsExistingProfilesEmptyLayoutsAndInvalidData() throws Exception {
        Path file = profile.resolve(".dashboard-v1");
        var store = new DashboardStore(file);
        store.load();
        assertFalse(Files.exists(file));
        assertEquals(DashboardLayout.DEFAULT, store.current());
        var empty = new DashboardLayout(List.of(), List.of(), List.of(), true);
        store.save(empty);
        var reopened = new DashboardStore(file);
        reopened.load();
        assertEquals(empty, reopened.current());
        for (var invalid : List.of("position=top\nCOUNTERS=NOTES\nLEFT=BACKUP\nRIGHT=BACKUP",
                "position=top\nCOUNTERS=FOO\nLEFT=\nRIGHT=", "position=top\nLEFT=RECENT", "x".repeat(2049))) {
            Files.writeString(file, invalid);
            reopened.load();
            assertEquals(DashboardLayout.DEFAULT, reopened.current());
            assertEquals(invalid, Files.readString(file));
        }
    }

    @Test void failedSavePreservesTheLastGoodLayoutAndCleansUp() throws Exception {
        Path file = profile.resolve("layout");
        var store = new DashboardStore(file);
        store.save(DashboardLayout.DEFAULT.without(RECENT));
        Files.delete(file);
        Files.createDirectory(file);
        assertThrows(IOException.class, () -> store.save(DashboardLayout.DEFAULT));
        assertFalse(store.current().contains(RECENT));
        try (var files = Files.list(profile)) {
            assertEquals(1, files.count());
        }
    }
}
