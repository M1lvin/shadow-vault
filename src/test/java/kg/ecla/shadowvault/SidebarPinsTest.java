package kg.ecla.shadowvault;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class SidebarPinsTest {
    @TempDir Path temp;

    @Test void oversizedPinsAreIgnoredAndNotReplacedUntilReload() throws Exception {
        Path file = temp.resolve("pins");
        String malformed = "2\n" + "x".repeat(4 * 1024 * 1024);
        Files.writeString(file, malformed);
        var pins = new SidebarPins(file, Runnable::run);
        pins.load();
        assertFalse(pins.contains(2));
        pins.set(3, true);
        assertEquals((long) malformed.length(), Files.size(file));
        Files.writeString(file, "2\ninvalid\n-1\n2");
        pins.load();
        assertTrue(pins.contains(2));
        assertFalse(pins.contains(3));
        assertFalse(pins.contains(-1));
        pins.set(3, true);
        pins.load();
        assertTrue(pins.contains(3));
    }
}
