package kg.ecla.shadowvault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CancellationException;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.UnlockFactor;
import kg.ecla.shadowvault.service.ValidationException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static kg.ecla.shadowvault.model.UnlockMethod.*;
import static org.junit.jupiter.api.Assertions.*;

@Tag("personal")
class UnlockMethodsTest {
    @TempDir Path temp;
    private AppContext app;
    private Session session;
    private Path key;
    private UnlockFactor file;

    private char[] master() { return "sample master phrase".toCharArray(); }
    private char[] pin() { return "48106297".toCharArray(); }

    private AppContext open(String folder) throws Exception {
        var context = new AppContext(temp.resolve(folder).resolve("vault.db"), Clock.systemUTC());
        context.initialize();
        return context;
    }

    @BeforeEach void start() throws Exception {
        app = open("device");
        app.auth.register("Demo", master(), master());
        session = app.auth.login("Demo", master()).session();
        key = temp.resolve("key.svkey");
        file = app.keyFile(key);
    }

    @AfterEach void stop() throws Exception {
        app.close();
        assertTrue(app.awaitClosed(10));
    }

    @Test void keyFileReopensEncryptedDataAndCanBeDisabled() throws Exception {
        var entry = new LoginData("Test", "", Category.NONE, "sample", "example", "sample note");
        var id = app.vault.create(session, entry);
        var pass = master();
        var code = pin();
        assertEquals(0, app.auth.configure(session, pass, code, KEY_FILE, file));
        assertArrayEquals(new char[pass.length], pass);
        assertArrayEquals(new char[code.length], code);
        assertEquals(32, Files.size(key));
        var backup = temp.resolve("backup.db");
        app.backup.create(session, backup);
        stop();
        app = open("device");
        assertEquals(Set.of(KEY_FILE), app.auth.linked());
        session = app.auth.unlock(app.keyFile(key), pin()).session();
        assertTrue(app.auth.isCurrent(session));
        assertEquals(entry, app.vault.read(session, id));
        assertThrows(SecurityException.class, () -> app.backup.restore(session, backup));
        assertTrue(app.auth.isCurrent(session));
        assertThrows(ValidationException.class, () ->
                app.auth.configure(session, "wrong".toCharArray(), new char[0], KEY_FILE, null));
        assertTrue(app.auth.linked().contains(KEY_FILE));
        app.auth.configure(session, master(), new char[0], KEY_FILE, null);
        assertTrue(Files.exists(key));
        app.auth.logout();
        assertThrows(IOException.class, () -> app.auth.unlock(file, pin()));
        assertEquals(entry, app.vault.read(app.auth.login("Demo", master()).session(), id));
        Files.createDirectory(temp.resolve("restored"));
        Files.copy(backup, temp.resolve("restored/vault.db"));
        var other = open("restored");
        try (other) {
            assertTrue(other.auth.linked().isEmpty());
            assertThrows(IOException.class, () -> other.auth.unlock(other.keyFile(key), pin()));
            assertEquals(entry, other.vault.read(other.auth.login("Demo", master()).session(), id));
        }
        assertTrue(other.awaitClosed(10));
    }

    @Test void enrollmentChecksMasterSessionPinAndDestination() throws Exception {
        assertThrows(ValidationException.class, () -> app.auth.configure(session, master(), new char[0], KEY_FILE, file));
        assertThrows(ValidationException.class, () ->
                app.auth.configure(session, "wrong".toCharArray(), pin(), KEY_FILE, file));
        assertThrows(ValidationException.class, () ->
                app.auth.configure(session, master(), "12345678".toCharArray(), KEY_FILE, file));
        assertFalse(Files.exists(key));
        assertThrows(IOException.class, () -> app.auth.configure(session, master(), pin(), KEY_FILE,
                app.keyFile(temp.resolve("device/inside.svkey"))));
        Files.writeString(key, "existing");
        assertThrows(IOException.class, () -> app.auth.configure(session, master(), pin(), KEY_FILE, file));
        assertEquals("existing", Files.readString(key));
        assertTrue(app.auth.linked().isEmpty());
        app.auth.logout();
        assertThrows(CancellationException.class, () -> app.auth.configure(session, master(), pin(), KEY_FILE, file));
    }

    @Test void wrongKeyAndPinShareSqliteLimitWithPassword() throws Exception {
        app.auth.configure(session, master(), pin(), KEY_FILE, file);
        app.auth.logout();
        var other = app.keyFile(Files.write(temp.resolve("other.svkey"), new byte[32]));
        assertNull(app.auth.unlock(other, pin()).session());
        var bad = pin();
        bad[0] = '9';
        assertNull(app.auth.unlock(file, bad).session());
        assertArrayEquals(new char[bad.length], bad);
        for (int i = 0; i < 3; i++)
            assertNull(app.auth.login("Demo", "wrong".toCharArray()).session());
        assertTrue(app.auth.status().lockedUntil() > app.clock.millis());
        assertNull(app.auth.unlock(file, pin()).session());
        assertNull(app.auth.login("Demo", master()).session());
    }

    @Test void alteredEnvelopeAndOtherOwnerFailClosed() throws Exception {
        app.auth.configure(session, master(), pin(), KEY_FILE, file);
        app.auth.logout();
        var path = temp.resolve("device/.shadow-vault-file-v1");
        var other = open("other");
        try (other) {
            other.auth.register("Demo", master(), master());
            Files.copy(path, temp.resolve("other/.shadow-vault-file-v1"));
            assertTrue(other.auth.linked().isEmpty());
            assertThrows(IOException.class, () -> other.auth.unlock(other.keyFile(key), pin()));
        }
        assertTrue(other.awaitClosed(10));
        var bytes = Files.readAllBytes(path);
        bytes[bytes.length - 1] ^= 1;
        Files.write(path, bytes);
        assertNull(app.auth.unlock(file, pin()).session());
        Files.write(path, Arrays.copyOf(bytes, 4));
        assertTrue(app.auth.linked().isEmpty());
        assertNotNull(app.auth.login("Demo", master()).session());
    }

    @Test void browserResultCannotSurviveLogoutOrOverrideAnotherMethod() throws Exception {
        final class SimulatedAccount implements UnlockFactor {
            byte[] data;
            boolean cancel;
            public kg.ecla.shadowvault.model.UnlockMethod method() { return GOOGLE; }
            public String create(byte[] material) { data = material.clone(); return "demo-file"; }
            public byte[] read(String ref) {
                assertEquals("demo-file", ref);
                if (cancel) app.auth.logout();
                return data.clone();
            }
        }
        var google = new SimulatedAccount();
        app.auth.configure(session, master(), pin(), KEY_FILE, file);
        app.auth.configure(session, master(), pin(), GOOGLE, google);
        assertEquals(Set.of(KEY_FILE, GOOGLE), app.auth.linked());
        app.auth.logout();
        google.cancel = true;
        assertThrows(CancellationException.class, () -> app.auth.unlock(google, pin()));
        google.cancel = false;
        session = app.auth.unlock(google, pin()).session();
        assertNotNull(session);
        app.auth.configure(session, master(), new char[0], GOOGLE, null);
        assertEquals(Set.of(KEY_FILE), app.auth.linked());
        app.auth.logout();
        assertNotNull(app.auth.unlock(file, pin()).session());
    }
}
