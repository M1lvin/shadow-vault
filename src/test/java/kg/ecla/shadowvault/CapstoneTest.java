package kg.ecla.shadowvault;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import kg.ecla.shadowvault.model.UnlockMethod;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Tag("capstone")
class CapstoneTest {
    @Test void noDeviceLoginOrEnrollmentEvenWithARealSession(@TempDir Path temp) throws Exception {
        var app = new AppContext(temp.resolve("profile/vault.db"), Clock.systemUTC());
        try (app) {
            app.initialize();
            assertFalse(app.auth.allowsDeviceLinks());
            var master = UUID.randomUUID().toString();
            app.auth.register("Demo", master.toCharArray(), master.toCharArray());
            var session = app.auth.login("Demo", master.toCharArray()).session();
            assertNotNull(session);
            var key = temp.resolve("test.svkey");
            var factor = app.keyFile(key);
            char[] pass = master.toCharArray();
            char[] pin = "48106297".toCharArray();
            assertThrows(SecurityException.class, () ->
                    app.auth.configure(session, pass, pin, UnlockMethod.KEY_FILE, factor));
            assertArrayEquals(new char[pass.length], pass);
            assertArrayEquals(new char[pin.length], pin);
            assertFalse(Files.exists(key));
            assertTrue(app.auth.linked().isEmpty());
            app.auth.logout();
            assertThrows(SecurityException.class, () -> app.auth.unlock(factor, new char[8]));
            assertThrows(SecurityException.class, () -> app.auth.unlock(app.google, new char[8]));
            assertFalse(Files.exists(temp.resolve("profile/.shadow-vault-file-v1")));
            assertFalse(Files.exists(temp.resolve("profile/.shadow-vault-google-v1")));
        }
        assertTrue(app.awaitClosed(10));
    }
}
