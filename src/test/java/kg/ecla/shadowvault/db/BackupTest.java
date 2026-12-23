package kg.ecla.shadowvault.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Clock;
import java.util.UUID;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.security.PasswordHasher;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class BackupTest {
    @TempDir Path temp;
    private final NoteData note = new NoteData("Field memo", Category.NONE, "Fictional memo");
    private final LoginData login = new LoginData("Archive", "https://example.test",
            new Category(2, "Work"), "fixture user", "fixture passphrase", "");

    @Test void snapshotRestoresAnotherOwnerAndKeepsCiphertextAndIds() throws Exception {
        Path snapshot = temp.resolve("Автор's snapshot.db");
        UUID noteId;
        UUID loginId;
        try (var source = new Fixture(temp.resolve("source.db"), "Archive owner")) {
            noteId = source.vault.create(source.session, note);
            loginId = source.vault.create(source.session, login);
            source.backup.create(source.session, snapshot);
            byte[] initial = Files.readAllBytes(snapshot);
            source.backup.create(source.session, snapshot);
            assertTrue(Files.size(snapshot) > 0);
            assertFalse(new String(initial, java.nio.charset.StandardCharsets.ISO_8859_1).contains(note.note()));
            assertEquals(envelope(source.db.vaultFile(), loginId), envelope(snapshot, loginId));
        }

        byte[] before = Files.readAllBytes(snapshot);
        try (var target = new Fixture(temp.resolve("target.db"), "Current owner")) {
            UUID other = target.vault.create(target.session, new NoteData("Newer", Category.NONE, "New draft"));
            assertTrue(target.backup.restore(target.session, snapshot).registered());
            assertFalse(target.auth.isCurrent(target.session));
            assertThrows(IllegalStateException.class, () -> target.vault.read(target.session, other));
            assertNull(target.auth.login("Archive owner", password("Current owner")).session());
            var restored = target.auth.login("Archive owner", password("Archive owner")).session();
            assertNotNull(restored);
            assertEquals(note, target.vault.read(restored, noteId));
            assertEquals(login, target.vault.read(restored, loginId));
            assertEquals(2, target.vault.list(restored, "", Category.ALL).itemCount());
            assertArrayEquals(before, Files.readAllBytes(snapshot));
        }
    }

    @Test void restoringKeepsAUsableCopyAndRejectsChangedFiles() throws Exception {
        Path live = temp.resolve("live.db");
        Path incoming = temp.resolve("incoming.db");
        try (var f = new Fixture(live, "Owner")) {
            var id = f.vault.create(f.session, note);
            f.backup.create(f.session, incoming);
            var preview = f.backup.inspect(f.session, incoming);
            assertEquals(Files.size(incoming), preview.size());
            assertEquals(Files.getLastModifiedTime(incoming).toInstant(), preview.modified());
            var revised = new NoteData("Newer", Category.NONE, "Updated text");
            f.vault.update(f.session, id, revised);
            byte[] original = Files.readAllBytes(live);
            var another = temp.resolve("another.db");
            f.backup.create(f.session, another);
            var pristine = Files.readAllBytes(incoming);
            Files.write(incoming, Files.readAllBytes(another));
            Files.setLastModifiedTime(incoming, java.nio.file.attribute.FileTime.from(preview.modified()));
            assertThrows(IOException.class, () -> f.backup.restore(f.session, preview));
            assertArrayEquals(original, Files.readAllBytes(live));
            assertTrue(f.auth.isCurrent(f.session));
            Files.write(incoming, pristine);
            f.backup.restore(f.session, f.backup.inspect(f.session, incoming));
            Path recovery;
            try (var paths = Files.list(temp)) {
                recovery = paths.filter(path -> path.getFileName().toString().startsWith("before-restore-"))
                        .findFirst().orElseThrow();
            }
            assertArrayEquals(original, Files.readAllBytes(recovery));
            var current = f.auth.login("Owner", password("Owner")).session();
            assertEquals(note, f.vault.read(current, id));
            assertThrows(IOException.class, () -> f.backup.create(current, recovery));
            f.backup.restore(current, recovery);
            var recovered = f.auth.login("Owner", password("Owner")).session();
            assertEquals(revised, f.vault.read(recovered, id));
        }
    }

    @Test void failureAfterSwapRollsBackExactBytesWithoutReleasingTheLock() throws Exception {
        Path original = temp.resolve("live.db");
        try (var f = new Fixture(original, "Owner")) {
            var id = f.vault.create(f.session, note);
            Path snapshot = temp.resolve("previous.db");
            f.backup.create(f.session, snapshot);
            f.vault.update(f.session, id, new NoteData("Current title", Category.NONE, "Current data"));
            byte[] before = Files.readAllBytes(original);
            var failure = new BackupService(new BackupDao(f.db, installed -> {
                assertArrayEquals(Files.readAllBytes(snapshot), Files.readAllBytes(installed));
                try (var rival = new Database(original)) {
                    assertThrows(Database.AlreadyOpen.class, rival::open);
                }
                throw new IOException("Injected re-open failure.");
            }), f.auth);
            var error = assertThrows(IOException.class, () -> failure.restore(f.session, snapshot));
            assertTrue(error.getMessage().contains("previous vault was restored"));
            assertArrayEquals(before, Files.readAllBytes(original));
            assertTrue(f.auth.isCurrent(f.session));
            assertEquals("Current title", f.vault.read(f.session, id).title());
            try (var paths = Files.list(temp)) {
                assertFalse(paths.anyMatch(path -> path.getFileName().toString().startsWith(".shadow-vault-")));
            }
        }
    }

    @Test void rejectsUnsafeInputsAndKeepsTheCurrentVaultAndExistingBackup() throws Exception {
        Path original = temp.resolve("live.db");
        try (var f = new Fixture(original, "Owner")) {
            f.vault.create(f.session, note);
            Path backup = temp.resolve("backup.db");
            f.backup.create(f.session, backup);
            byte[] oldBackup = Files.readAllBytes(backup);
            byte[] live = Files.readAllBytes(original);
            Path invalid = temp.resolve("invalid.db");
            Files.writeString(invalid, "This is not SQLite");
            assertThrows(java.sql.SQLException.class, () -> f.backup.restore(f.session, invalid));
            assertThrows(IOException.class, () -> f.backup.restore(f.session, original));
            assertThrows(IOException.class, () -> f.backup.create(f.session, original.resolveSibling("live.db.lock")));
            Path alias = Files.createLink(temp.resolve("alias.db"), original);
            assertThrows(IOException.class, () -> f.backup.create(f.session, alias));
            assertThrows(IOException.class, () -> f.backup.restore(f.session, alias));

            Path version = Files.copy(backup, temp.resolve("wrong version.db"));
            try (var c = DriverManager.getConnection("jdbc:sqlite:" + version.toUri())) {
                Database.execute(c, "PRAGMA user_version = 42");
            }
            assertThrows(java.sql.SQLException.class, () -> f.backup.restore(f.session, version));
            Path sidecar = Files.createFile(temp.resolve("backup.db-wal"));
            assertThrows(IOException.class, () -> f.backup.restore(f.session, backup));
            assertThrows(IOException.class, () -> f.backup.create(f.session, backup));
            Files.delete(sidecar);
            assertArrayEquals(live, Files.readAllBytes(original));
            assertArrayEquals(oldBackup, Files.readAllBytes(backup));

            f.auth.logout();
            assertThrows(IllegalStateException.class, () -> f.backup.create(f.session, backup));
            assertThrows(IllegalStateException.class, () -> f.backup.restore(f.session, backup));
        }
    }

    @Test void backupCannotReplaceProfileFilesOrStagingFiles() throws Exception {
        try (var f = new Fixture(temp.resolve("vault.db"), "Owner")) {
            for (String name : java.util.List.of(".dashboard-v1", ".PREFERENCES-v1", ".tour-v1-complete",
                    ".SHADOW-VAULT-sidebar-pins", ".shadow-vault-library-v1", ".SHADOW-VAULT-rollback-7.bak",
                    "prefs-17.tmp", "layout-23.tmp")) {
                Path marker = Files.writeString(temp.resolve(name), "Original preference");
                assertThrows(IOException.class, () -> f.backup.create(f.session, marker), name);
                assertEquals("Original preference", Files.readString(marker));
            }
            Path normal = temp.resolve("backup.db");
            f.backup.create(f.session, normal);
            assertTrue(Files.size(normal) > 0);
        }
    }

    @Test void restoreAndUnlockShareTheAttemptLimit() throws Exception {
        try (var f = new Fixture(temp.resolve("current.db"), "Owner")) {
            Path backup = temp.resolve("previous.db");
            f.backup.create(f.session, backup);
            f.auth.logout();
            var preview = f.backup.inspectAtSignIn(backup);
            for (int attempt = 0; attempt < 4; attempt++) {
                assertNull(f.auth.login("Owner", password("wrong")).session());
            }
            var rejected = f.backup.restoreAtSignIn(preview, "Owner", password("wrong"));
            assertNull(rejected.restored());
            assertTrue(rejected.lockedUntil() > 0);
            var blocked = f.backup.restoreAtSignIn(preview, "Owner", password("Owner"));
            assertNull(blocked.restored());
            assertEquals(rejected.lockedUntil(), blocked.lockedUntil());
            assertEquals(rejected.lockedUntil(), f.auth.login("Owner", password("Owner")).lockedUntil());
            try (var files = Files.list(temp)) {
                assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith("before-restore-")));
            }
        }
    }

    @Test void unusableMetadataIsRejectedBeforeReplacement() throws Exception {
        Path original = temp.resolve("vault.db");
        try (var f = new Fixture(original, "Owner")) {
            var id = f.vault.create(f.session, note);
            byte[] before = Files.readAllBytes(original);
            Path snapshot = temp.resolve("snapshot.db");
            for (String sql : java.util.List.of("UPDATE users SET username=' Owner '",
                    "UPDATE categories SET id=2147483648 WHERE id=1",
                    "UPDATE vault_entries SET website='https://example.test'",
                    "UPDATE vault_entries SET title='   '",
                    "UPDATE vault_entries SET created_at='2025-02-30'")) {
                f.backup.create(f.session, snapshot);
                try (var c = DriverManager.getConnection("jdbc:sqlite:" + snapshot.toUri())) {
                    Database.execute(c, sql);
                }
                assertThrows(java.sql.SQLException.class, () -> f.backup.restore(f.session, snapshot), sql);
                assertArrayEquals(before, Files.readAllBytes(original));
                assertEquals(note, f.vault.read(f.session, id));
            }
        }
    }

    @Test void blockedRollbackPreservesRecoveryFileAndDisablesAccess() throws Exception {
        Path original = temp.resolve("live.db");
        try (var f = new Fixture(original, "Owner")) {
            var id = f.vault.create(f.session, note);
            Path snapshot = temp.resolve("previous.db");
            f.backup.create(f.session, snapshot);
            f.vault.update(f.session, id, new NoteData("Current title", Category.NONE, "Current data"));
            byte[] before = Files.readAllBytes(original);
            var failure = new BackupService(new BackupDao(f.db, installed -> {
                Files.move(installed, temp.resolve("installed.db"));
                Files.createDirectory(installed);
                Files.writeString(installed.resolve("blocker"), "Temporary fixture");
                throw new IOException("Injected rollback obstruction.");
            }), f.auth);
            var error = assertThrows(BackupDao.RecoveryRequired.class,
                    () -> failure.restore(f.session, snapshot));
            assertArrayEquals(before, Files.readAllBytes(error.rollbackFile()));
            assertFalse(f.auth.isCurrent(f.session));
            assertThrows(IllegalStateException.class, f.auth::status);
            assertThrows(IllegalStateException.class, () -> f.vault.read(f.session, id));
        }
    }

    private static String envelope(Path file, UUID id) throws Exception {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + file.toUri() + "?mode=ro");
             var ps = c.prepareStatement("SELECT encrypted_password FROM vault_entries WHERE id=?")) {
            ps.setString(1, id.toString());
            try (var results = ps.executeQuery()) {
                assertTrue(results.next());
                return results.getString(1);
            }
        }
    }

    private static char[] password(String owner) { return ("temporary fixture for " + owner).toCharArray(); }

    private static final class Fixture implements AutoCloseable {
        final Database db;
        final AuthService auth;
        final VaultService vault;
        final BackupService backup;
        final Session session;

        Fixture(Path file, String owner) throws Exception {
            db = new Database(file);
            db.open();
            var clock = Clock.systemUTC();
            auth = new AuthService(db, new UserDao(), new PasswordHasher(), clock);
            vault = new VaultService(db, new EntryDao(), auth, clock);
            backup = new BackupService(new BackupDao(db), auth);
            auth.register(owner, password(owner), password(owner));
            session = auth.login(owner, password(owner)).session();
        }

        @Override public void close() throws IOException {
            auth.logout();
            db.close();
        }
    }
}
