package kg.ecla.shadowvault.service;

import java.nio.file.Files;
import java.nio.file.Path;
import kg.ecla.shadowvault.service.WorkspaceStore.Layout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceStoreTest {
    @TempDir Path profile;

    @Test void geometryIsBoundedAndInvalidFilesAreLeftUntouched() throws Exception {
        var file = profile.resolve("workspace");
        var store = new WorkspaceStore(file);
        store.load();
        assertEquals(Layout.DEFAULT, store.current());
        store.save(new Layout(1000, 0, true));
        var reopened = new WorkspaceStore(file);
        reopened.load();
        assertEquals(new Layout(320, 320, true), reopened.current());
        String invalid = "235,400,true".repeat(100);
        Files.writeString(file, invalid);
        reopened.load();
        assertEquals(Layout.DEFAULT, reopened.current());
        assertEquals(invalid, Files.readString(file));
    }
}
