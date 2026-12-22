package kg.ecla.shadowvault;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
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

    private List<String> encrypted(UUID id) throws SQLException {
        return db.transaction(c -> {
            try (var ps = c.prepareStatement("""
                    SELECT encrypted_login, encrypted_password, encrypted_note
                    FROM vault_entries WHERE id=?
                    """)) {
                ps.setString(1, id.toString());
                try (var rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    return List.of(rs.getString(1), rs.getString(2), rs.getString(3));
                }
            }
        });
    }

    @Test void starterCategoriesAreLimitedAndStayDeletedAfterReopen() throws Exception {
        register();
        var s = login();
        var starters = vault.categories(s).stream().map(CategorySummary::category)
                .filter(category -> category.id() != null).toList();
        assertEquals(List.of("Personal", "Work", "Education"), starters.stream().map(Category::name).toList());
        for (Category category : starters) vault.deleteCategory(s, category);
        auth.logout();
        db.close();
        db.open();
        assertEquals(List.of(Category.NONE), vault.categories(login()).stream().map(CategorySummary::category).toList());
    }

    @Test void categoryNamesAreCanonicalAndDuplicatesAreRejected() throws Exception {
        register();
        var s = login();
        int original = vault.categories(s).size();
        var group = vault.saveCategory(s, null, "   Проект   A   ", " A description ");
        assertEquals("Проект A", group.name());
        assertEquals("A description", vault.categories(s).stream()
                .filter(g -> group.equals(g.category())).findFirst().orElseThrow().description());
        for (String invalid : List.of("", "  ", "a".repeat(65), "ПРОЕКТ A", " Work  ",
                "Uncategorized", "all categories")) {
            assertThrows(ValidationException.class, () -> vault.saveCategory(s, null, invalid, ""));
        }
        assertThrows(ValidationException.class, () -> vault.saveCategory(s, group, "personal", ""));
        assertThrows(ValidationException.class, () -> vault.saveCategory(s, group, "Test", "a".repeat(501)));
        assertThrows(ValidationException.class, () -> vault.deleteCategory(s, Category.NONE));
        var renamed = vault.saveCategory(s, group, "O'Brien's archive", "Renamed");
        assertEquals(group.id(), renamed.id());
        assertTrue(vault.categories(s).contains(new CategorySummary(renamed, "Renamed", 0, 0)));
        vault.deleteCategory(s, renamed);
        assertEquals(original, vault.categories(s).size());
    }

    @Test void auditCountsExactReuseAndDistinctFindingsAcrossAllLogins() throws Exception {
        register();
        var s = login();
        assertEquals(0, vault.audit(s).checked());
        vault.create(s, new NoteData("Only note", Category.NONE, "password"));
        assertEquals(0, vault.audit(s).checked());
        var ids = new java.util.ArrayList<UUID>();
        for (String fixture : List.of("password", "password", "password", "Password", " password",
                "åDifferentFixture", "åDifferentFixture", "abcabcabcabcabcabc")) {
            ids.add(vault.create(s, new LoginData("Item " + ids.size(), "", Category.NONE, "test", fixture, "test note")));
        }
        var report = vault.audit(s);
        assertEquals(8, report.checked());
        assertEquals(6, report.weak());
        assertEquals(6, report.attention());
        assertEquals(3, report.reused());
        assertEquals(1, report.reuseGroups());
        var first = report.findings().getFirst();
        assertEquals(ids.getFirst(), first.id());
        assertEquals(List.of("Shorter than 12 characters.", "Matches a common password example.", "Used in 3 items."),
                first.reasons());
        assertTrue(first.weak() && first.reused());
        assertEquals(report.weak(), report.findings().stream().filter(f -> f.weak()).count());
        assertEquals(report.reused(), report.findings().stream().filter(f -> f.reused()).count());
        assertEquals(List.of("id", "title", "category", "weak", "reused", "reasons"),
                Arrays.stream(first.getClass().getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList());
        vault.update(s, ids.getFirst(), new LoginData("Item 0", "", Category.NONE, "test", "A distinct test fixture", "test note"));
        assertEquals(2, vault.audit(s).reused());
        vault.delete(s, ids.get(1));
        assertEquals(0, vault.audit(s).reuseGroups());
        assertEquals(7, vault.audit(s).checked());
    }

    @Test void auditFlagsEmptyLoginsAndFailsClosedOnCorruptionOrLogout() throws Exception {
        register();
        var s = login();
        for (String title : List.of("Missing A", "Missing B")) {
            db.transaction(c -> {
                new EntryDao().insert(c, s.crypto(), UUID.randomUUID(),
                        new LoginData(title, "", Category.NONE, "fixture", "", ""), java.time.LocalDate.now());
                return null;
            });
        }
        var report = vault.audit(s);
        assertEquals(2, report.attention());
        assertEquals(0, report.weak());
        assertEquals(0, report.reused());
        assertEquals(List.of("Missing password in stored login."), report.findings().getFirst().reasons());
        assertEquals("", vault.read(s, report.findings().getFirst().id()).password());
        sql("UPDATE vault_entries SET encrypted_password = 'bad' WHERE title = 'Missing B'");
        assertThrows(SecurityException.class, () -> vault.audit(s));
        auth.logout();
        assertThrows(IllegalStateException.class, () -> vault.audit(s));
    }

    @Test void mixedEntriesSurviveCategoryChangesWithoutReEncryption() throws Exception {
        register();
        var s = login();
        var group = vault.saveCategory(s, null, "Seminar", "");
        UUID loginId = vault.create(s, new LoginData("Login", "https://example.test", group, "test", "sample", ""));
        UUID noteId = vault.create(s, new NoteData("Checklist", Category.NONE, "Private line"));
        var beforeLogin = encrypted(loginId);
        var beforeNote = encrypted(noteId);
        vault.update(s, noteId, new NoteData("Checklist", group, "Private line"));
        assertEquals(beforeNote, encrypted(noteId));
        assertTrue(vault.categories(s).contains(new CategorySummary(group, "", 2, 1)));
        var renamed = vault.saveCategory(s, group, "Workshop", "Two items");
        var all = vault.list(s, "", renamed);
        assertEquals(2, all.items().size());
        assertTrue(all.items().stream().allMatch(i -> renamed.equals(i.category())));
        assertEquals(1, vault.list(s, "", renamed, true).counts().get(renamed));
        assertEquals(2, all.counts().get(renamed));
        assertThrows(SQLException.class, () -> vault.update(s, loginId, new NoteData("Change", renamed, "No")));
        vault.deleteCategory(s, renamed);
        var unassigned = vault.list(s, "", Category.NONE);
        assertEquals(2, unassigned.items().size());
        assertEquals(2, unassigned.counts().get(Category.NONE));
        assertEquals(noteId, vault.list(s, "", Category.NONE, true).items().getFirst().id());
        assertEquals(Category.NONE, vault.read(s, noteId).category());
        assertEquals(Category.NONE, vault.read(s, loginId).category());
        assertEquals(beforeNote, encrypted(noteId));
        assertEquals(beforeLogin, encrypted(loginId));
    }

    @Test void searchMatchesUnicodeMetadataAcrossCaseAndCanonicalForms() throws Exception {
        register();
        var s = login();
        UUID memo = vault.create(s, new NoteData("Мой Cafe\u0301 %_План", Category.NONE, "Скрытый текст"));
        UUID login = vault.create(s, new LoginData("Example", "https://example.test/САЙТ",
                new Category(2, "Work"), "Скрытый логин", "Скрытый пароль", ""));
        assertEquals(memo, vault.list(s, "МОИ\u0306 CAFÉ", Category.NONE, true).items().getFirst().id());
        assertEquals(memo, vault.list(s, "%_план", Category.ALL).items().getFirst().id());
        assertEquals(login, vault.list(s, "сайт", Category.ALL).items().getFirst().id());
        assertTrue(vault.list(s, "сайт", Category.NONE).items().isEmpty());
        assertTrue(vault.list(s, "сайт", Category.ALL, true).items().isEmpty());
        assertTrue(vault.list(s, "скрытый", Category.ALL).items().isEmpty());
    }

    @Test void secureNotesAreEncryptedSearchableByTitleAndPersistAcrossReopen() throws Exception {
        register();
        var s = login();
        String body = "  Вымышленный текст  \n\n\tsecond line with spaces   \n";
        var note = new NoteData("Review %_notes", Category.NONE, body);
        UUID id = vault.create(s, note);
        vault.create(s, new LoginData("Other", "https://review.example", Category.NONE, "a", "b", "c"));
        var results = vault.list(s, "review", Category.ALL, true);
        assertEquals(1, results.total());
        assertEquals(1, results.items().size());
        assertEquals(EntryType.NOTE, results.items().getFirst().type());
        assertEquals(2, vault.list(s, "review", Category.ALL).items().size());
        assertTrue(vault.list(s, "second line", Category.ALL, true).items().isEmpty());
        assertEquals(id, vault.list(s, "%_", Category.NONE, true).items().getFirst().id());
        assertFalse(note.toString().contains(body));
        var raw = encrypted(id);
        assertEquals(3, raw.stream().distinct().count());
        for (int i = 0; i < raw.size(); i++) {
            assertFalse(raw.get(i).contains("second line"));
            int bytes = java.util.Base64.getDecoder().decode(raw.get(i)).length;
            assertEquals(28 + (i == 2 ? body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length : 0), bytes);
        }
        assertEquals(note, vault.read(s, id));
        var revised = new NoteData("Edited", Category.NONE, body + "\n ");
        vault.update(s, id, revised);
        assertNotEquals(raw.get(2), encrypted(id).get(2));
        auth.logout();
        db.close();
        db.open();
        services(10);
        var reopened = login();
        assertEquals(revised, vault.read(reopened, id));
        vault.delete(reopened, id);
        assertEquals(0, vault.list(reopened, "", Category.ALL, true).total());
        assertEquals(1, vault.list(reopened, "", Category.ALL).total());
    }

    @Test void noteRulesAreIndependentOfLoginRules() {
        for (String invalid : List.of("", "   \t\n", "x".repeat(VaultService.NOTE_LIMIT + 1))) {
            assertThrows(ValidationException.class, () -> VaultService.validate(
                    new NoteData("Title", Category.NONE, invalid)));
        }
        assertThrows(ValidationException.class, () -> VaultService.validate(new NoteData(" ", Category.NONE, "x")));
        assertThrows(ValidationException.class, () -> VaultService.validate(
                new LoginData("Title", "", Category.NONE, "", "pwd", "x")));
        assertThrows(ValidationException.class, () -> VaultService.validate(
                new LoginData("Title", "", Category.NONE, "username", "", "x")));
        var max = new NoteData("Title", Category.NONE, "ж".repeat(VaultService.NOTE_LIMIT));
        assertEquals(max, VaultService.validate(max));
    }

    @Test void oldSessionCannotAccessNotesOrManageCategories() throws Exception {
        register();
        var s = login();
        var group = vault.saveCategory(s, null, "Local", "");
        var note = new NoteData("Draft", group, "Example");
        var id = vault.create(s, note);
        auth.logout();
        assertThrows(IllegalStateException.class, () -> vault.categories(s));
        assertThrows(IllegalStateException.class, () -> vault.saveCategory(s, null, "New", ""));
        assertThrows(IllegalStateException.class, () -> vault.saveCategory(s, group, "Edited", ""));
        assertThrows(IllegalStateException.class, () -> vault.deleteCategory(s, group));
        assertThrows(IllegalStateException.class, () -> vault.list(s, "", Category.ALL, true));
        assertThrows(IllegalStateException.class, () -> vault.read(s, id));
        assertThrows(IllegalStateException.class, () -> vault.create(s, note));
        assertThrows(IllegalStateException.class, () -> vault.update(s, id, note));
        assertThrows(IllegalStateException.class, () -> vault.delete(s, id));
        assertEquals(note, vault.read(login(), id));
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

    @Test void truncatedOrMissingDatabaseIsNotSilentlyRecreated() throws Exception {
        Path truncated = Files.createFile(temp.resolve("truncated.db"));
        try (var other = new Database(truncated)) {
            assertThrows(SQLException.class, other::open);
        }
        assertEquals(0, Files.size(truncated));
        register();
        var session = login();
        Path moved = Files.move(file, file.resolveSibling("moved.db"));
        assertThrows(SQLException.class, () -> vault.list(session, "", Category.ALL));
        assertTrue(Files.notExists(file));
        assertThrows(java.io.IOException.class, () -> new BackupService(new BackupDao(db), auth)
                .create(session, temp.resolve("out.db")));
        assertTrue(Files.notExists(file));
        Files.move(moved, file);
        assertTrue(auth.status().registered());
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
