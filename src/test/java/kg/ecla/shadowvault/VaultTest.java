package kg.ecla.shadowvault;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import kg.ecla.shadowvault.db.*;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.security.PasswordHasher;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class VaultTest {
    @TempDir Path temp;
    private Database db;
    private Path file;
    private AuthService auth;
    private VaultService vault;
    private final Instant start = Instant.parse("2026-01-10T00:00:00Z");

    @BeforeEach void open() throws Exception {
        file = temp.resolve("данные and spaces/vault.db");
        db = new Database(file);
        db.open();
        services(0);
    }

    private void services(int seconds) {
        Clock clock = Clock.fixed(start.plusSeconds(seconds), ZoneOffset.UTC);
        auth = new AuthService(db, new UserDao(), new PasswordHasher(), clock);
        vault = new VaultService(db, new EntryDao(), auth, clock);
    }

    @AfterEach void close() throws Exception {
        if (auth != null) auth.logout();
        db.close();
    }

    private char[] password() { return "  testing fixture  ".toCharArray(); }

    private void register() throws SQLException {
        char[] chars = password();
        auth.register("  Owner  ", chars, password());
        assertArrayEquals(new char[chars.length], chars);
        assertTrue(auth.status().registered());
    }

    private Session login() throws SQLException {
        Session session = auth.login("Owner", password()).session();
        assertTrue(auth.isCurrent(session));
        return session;
    }

    // Only fixed test statements reach this helper.
    private void sql(String statement) throws SQLException {
        db.transaction(c -> {
            try (var ps = c.prepareStatement(statement)) { ps.execute(); }
            return null;
        });
    }

    @Test void singleInstanceAndUnknownSchemaFailClosed() throws Exception {
        try (var other = new Database(file)) {
            assertThrows(Database.AlreadyOpen.class, other::open);
        }
        sql("PRAGMA user_version = 9");
        db.close();
        byte[] original = Files.readAllBytes(file);
        assertThrows(SQLException.class, db::open);
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test void ownerCreationIsAtomicAndExclusive() throws Exception {
        assertFalse(auth.status().registered());
        assertThrows(ValidationException.class,
                () -> auth.register("Owner", "short".toCharArray(), "short".toCharArray()));
        assertThrows(ValidationException.class, () -> auth.register("Owner", password(), new char[8]));
        sql("CREATE TRIGGER reject_event BEFORE INSERT ON activity_log BEGIN SELECT RAISE(ABORT,'test'); END");
        assertThrows(SQLException.class, this::register);
        assertFalse(auth.status().registered());
        sql("DROP TRIGGER reject_event");
        register();
        assertThrows(IllegalStateException.class, this::register);
        assertThrows(SQLException.class, () -> sql("""
                INSERT INTO users(id,username,password_hash,key_salt,auth_iterations,key_iterations)
                SELECT 2,username,password_hash,key_salt,auth_iterations,key_iterations FROM users
                """));
        var owner = db.transaction(c -> new UserDao().owner(c).orElseThrow());
        assertFalse(owner.verifier().startsWith(owner.keySalt() + ":"));
        assertFalse(owner.toString().contains(owner.verifier()));
        assertThrows(IllegalStateException.class, () -> vault.list(null, "", Category.ALL));
    }

    @Test void lockoutSurvivesRestartAndExpiresAtExactlyThirtySeconds() throws Exception {
        register();
        assertNull(auth.login("owner", password()).session());
        for (int i = 0; i < 3; i++) {
            var attempt = auth.login("Owner", "incorrect".toCharArray());
            assertNull(attempt.session());
            assertEquals(0, attempt.lockedUntil());
        }
        long end = start.plusSeconds(30).toEpochMilli();
        assertEquals(end, auth.login("other", password()).lockedUntil());
        db.close();
        db.open();
        services(29);
        assertEquals(end, auth.status().lockedUntil());
        assertNull(auth.login("Owner", password()).session());
        services(30);
        login();
        assertEquals(0, auth.status().lockedUntil());
        auth.logout();
        assertEquals(0, auth.login("Owner", "wrong".toCharArray()).lockedUntil());
    }

    @Test void encryptedCrudJoinSearchReopenAndLogout() throws Exception {
        register();
        Session first = login();
        Listing empty = vault.list(first, "", Category.ALL);
        assertEquals(0, empty.total());
        Category work = new Category(2, "Work");
        LoginData data = new LoginData("O'Brien %_ OR '1'='1", "https://demo.example/path",
                work, "fixture-login-A", "fixture-password-B", "fixture-note-C");
        var id = vault.create(first, data);
        var joined = vault.list(first, "o'brien %_", work);
        assertEquals(1, joined.total());
        assertEquals(work, joined.items().getFirst().category());
        assertEquals(1, joined.counts().get(work));
        assertEquals(1, vault.list(first, "EXAMPLE", Category.ALL).items().size());
        assertTrue(vault.list(first, "' OR 1=1 --", Category.ALL).items().isEmpty());
        assertTrue(vault.list(first, "", Category.NONE).items().isEmpty());
        assertThrows(SQLException.class, () -> sql("UPDATE vault_entries SET category_id = 999"));
        db.transaction(c -> {
            try (var ps = c.prepareStatement("SELECT encrypted_login,encrypted_password,encrypted_note FROM vault_entries");
                 var rs = ps.executeQuery()) {
                assertTrue(rs.next());
                int column = 0;
                for (String secret : List.of(data.login(), data.password(), data.note())) {
                    String raw = rs.getString(++column);
                    assertFalse(raw.contains(secret));
                    assertTrue(java.util.Base64.getDecoder().decode(raw).length >= 28);
                    assertFalse(data.toString().contains(secret));
                }
            }
            return null;
        });
        auth.logout();
        assertFalse(auth.isCurrent(first));
        assertThrows(IllegalStateException.class, () -> vault.read(first, id));
        assertThrows(IllegalStateException.class, first::crypto);
        db.close();
        db.open();
        services(86400);
        Session second = login();
        assertThrows(IllegalStateException.class, () -> vault.delete(first, id));
        assertEquals(data, vault.read(second, id));
        vault.update(second, id, new LoginData("Edited", "", work, "changed", "test value", ""));
        assertEquals("changed", vault.read(second, id).login());
        sql("UPDATE vault_entries SET website = NULL");
        assertEquals("", vault.read(second, id).website());
        sql("DELETE FROM categories WHERE id = 2");
        Item item = vault.list(second, "", Category.NONE).items().getFirst();
        assertEquals(id, item.id());
        assertEquals(item.created().plusDays(1), item.updated());
        assertEquals("", vault.read(second, id).note());
        vault.delete(second, id);
        assertEquals(0, vault.list(second, "", Category.ALL).total());
        assertThrows(SQLException.class, () -> vault.delete(second, id));
    }

    @Test void damagedFileIsNeverRecreated() throws Exception {
        Path damaged = temp.resolve("damaged.db");
        byte[] original = new byte[512];
        Arrays.fill(original, (byte) 42);
        Files.write(damaged, original);
        try (var other = new Database(damaged)) {
            assertThrows(SQLException.class, other::open);
        }
        assertArrayEquals(original, Files.readAllBytes(damaged));
    }

    @Test void lockPrecedesKeyValidationAndUnknownKdfIsRejected() throws Exception {
        register();
        // Inject invalid metadata in this isolated test database only.
        db.transaction(c -> {
            try (var ps = c.prepareStatement("PRAGMA ignore_check_constraints = ON")) {
                ps.execute();
            }
            try (var ps = c.prepareStatement("""
                    UPDATE users SET failed_attempts=5, locked_until_epoch_ms=?, auth_iterations=1
                    """)) {
                ps.setLong(1, start.plusSeconds(30).toEpochMilli());
                assertEquals(1, ps.executeUpdate());
            }
            return null;
        });
        assertEquals(start.plusSeconds(30).toEpochMilli(), auth.login("Owner", password()).lockedUntil());
        services(30);
        assertThrows(SecurityException.class, () -> auth.login("Owner", password()));
    }

    @Test void damagedMetadataAndLostOwnerNeverStartANewVault() throws Exception {
        register();
        Session s = login();
        var id = vault.create(s, new LoginData("Sample", "", Category.NONE, "abc", "def", ""));
        sql("UPDATE vault_entries SET encrypted_login=encrypted_password");
        assertThrows(SecurityException.class, () -> vault.read(s, id));
        auth.logout();
        sql("UPDATE users SET key_salt='bad'");
        assertThrows(SecurityException.class, () -> auth.login("Owner", password()));
        sql("DELETE FROM activity_log");
        sql("DELETE FROM users");
        assertThrows(SQLException.class, auth::status);
        assertThrows(SQLException.class, this::register);
    }

    @Test void formRejectsUnsafeUrisAndMissingOrOversizeFields() {
        for (String url : List.of("file:///example", "javascript:test", "data:,xx", "http:opaque",
                "https://user@example.com", "https://test:70000")) {
            assertThrows(ValidationException.class, () -> VaultService.validate(
                    new LoginData("title", url, Category.NONE, "login", "pwd", "")));
        }
        for (String title : Arrays.asList(null, " ", "a".repeat(121))) {
            assertThrows(ValidationException.class, () -> VaultService.validate(
                    new LoginData(title, "", Category.NONE, "login", "pwd", "")));
        }
    }
}
