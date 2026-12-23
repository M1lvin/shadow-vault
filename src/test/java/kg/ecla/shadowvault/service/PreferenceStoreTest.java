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
                original.replace("theme=" + Preferences.DEFAULT.theme(), "theme=UNKNOWN"), "x".repeat(8200))) {
            Files.writeString(file, broken);
            store.load();
            assertFalse(store.configured());
            assertEquals(Preferences.DEFAULT, store.current());
            assertEquals(broken, Files.readString(file));
        }
        store.save(Preferences.DEFAULT);
        assertTrue(store.configured());
    }

    @Test void newProfilesUseBlackGlassAndExistingAuroraProfilesKeepTheirTheme() throws Exception {
        Path file = profile.resolve(".preferences-v1");
        var store = new PreferenceStore(file);
        store.load();
        assertEquals(Preferences.Theme.GLASS, store.current().theme());
        store.save(store.current());
        String existing = Files.readString(file).replace("theme=GLASS", "theme=AURORA");
        Files.writeString(file, existing);
        store.load();
        assertTrue(store.configured());
        assertEquals(Preferences.Theme.AURORA, store.current().theme());
        assertEquals(existing, Files.readString(file));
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

    @Test void legacyTextSizeAndNewPreferencesSurviveReopen() throws Exception {
        Path file = profile.resolve("old-preferences");
        var store = new PreferenceStore(file);
        store.save(Preferences.DEFAULT);
        var legacy = Files.readAllLines(file).stream()
                .filter(line -> !line.startsWith("textSize=") && !line.startsWith("showColumns="))
                .map(line -> line.replace("largeText=false", "largeText=true")).toList();
        Files.write(file, legacy);
        store.load();
        assertTrue(store.configured());
        assertEquals(16, store.current().textSize());
        assertFalse(store.current().showColumns());
        Files.writeString(file, Files.readString(file) + "\ntextSize=17\nshowColumns=true\n");
        store.load();
        store.save(store.current());
        store.load();
        assertEquals(17, store.current().textSize());
        assertTrue(store.current().showColumns());
        Files.writeString(file, Files.readString(file).replace("textSize=17", "textSize=999"));
        store.load();
        assertFalse(store.configured());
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
