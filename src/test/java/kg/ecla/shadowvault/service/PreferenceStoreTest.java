package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import kg.ecla.shadowvault.model.Preferences;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class PreferenceStoreTest {
    @TempDir Path profile;

    @Test void missingBrokenAndOversizedFilesDoNotBreakSignIn() throws Exception {
        var file = profile.resolve(".preferences-v1");
        var store = new PreferenceStore(file);
        store.load();
        assertFalse(store.configured());
        store.save(Preferences.DEFAULT);
        store.load();
        assertTrue(store.configured());
        assertEquals(Preferences.DEFAULT, store.current());
        String original = Files.readString(file);
        for (var broken : java.util.List.of(original.replace("lockMinutes=10", "lockMinutes=0"),
                original.replace("rounded=true", "rounded=maybe"), original.replace("length=20", "length=7"),
                original.replace("theme=AURORA", "theme=UNKNOWN"), "x".repeat(8200))) {
            Files.writeString(file, broken);
            store.load();
            assertFalse(store.configured());
            assertEquals(Preferences.DEFAULT, store.current());
            assertEquals(broken, Files.readString(file));
        }
        store.save(Preferences.DEFAULT);
        assertTrue(store.configured());
    }

    @Test void previousProfileKeepsItsHomeAndLoadsWithLiveScenery() throws Exception {
        Path file = profile.resolve("old-preferences");
        var prefs = new PreferenceStore(file);
        prefs.save(Preferences.DEFAULT);
        Files.write(file, Files.readAllLines(file).stream().filter(line -> !line.startsWith("liveScenery=")).toList());
        prefs.load();
        assertTrue(prefs.configured());
        assertEquals(Preferences.Home.ALL_ITEMS, prefs.current().home());
        assertTrue(prefs.current().liveScenery());
    }

    @Test void failedSaveDoesNotCommitOrLeaveATemporaryFile() throws Exception {
        var directory = Files.createDirectory(profile.resolve("unwritable"));
        var store = new PreferenceStore(directory);
        assertThrows(IOException.class, () -> store.save(Preferences.DEFAULT));
        assertFalse(store.configured());
        try (var files = Files.list(profile)) {
            assertEquals(1, files.count());
        }
    }
}
