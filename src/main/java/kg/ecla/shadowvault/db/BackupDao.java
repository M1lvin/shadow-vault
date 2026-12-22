package kg.ecla.shadowvault.db;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

public final class BackupDao {
    @FunctionalInterface
    interface InstalledCheck {
        long check(Path path) throws IOException, SQLException;
    }

    public static final class RecoveryRequired extends IOException {
        private final Path rollbackFile;

        RecoveryRequired(Path rollbackFile, Exception original, Exception rollback) {
            super("Automatic rollback failed.", original);
            this.rollbackFile = rollbackFile;
            addSuppressed(rollback);
        }

        public Path rollbackFile() { return rollbackFile; }
    }

    public record Preview(Path file, long size, Instant modified, String fingerprint) {}

    private static final String RECOVERY_PREFIX = "before-restore-";
    private final Database db;
    private final InstalledCheck installedCheck;

    public BackupDao(Database db) {
        this(db, path -> {
            long lockedUntil = SnapshotValidator.check(path);
            db.transaction(c -> {
                SchemaMigrator.migrate(c);
                return null;
            });
            return lockedUntil;
        });
    }

    BackupDao(Database db, InstalledCheck installedCheck) {
        this.db = db;
        this.installedCheck = installedCheck;
    }

    public void create(Path selected, Runnable requireSession) throws IOException, SQLException {
        synchronized (db) {
            db.requireAvailable();
            requireSession.run();
            Path destination = externalFile(selected);
            if (destination.getParent().equals(db.vaultFile().toRealPath().getParent())
                    && destination.getFileName().toString().toLowerCase(java.util.Locale.ROOT).startsWith(RECOVERY_PREFIX)) {
                throw new IOException("Keep the previous vault separate from manual backups.");
            }
            requireNoSidecars(destination);
            Path staged = Files.createTempFile(destination.getParent(), ".shadow-vault-backup-", ".tmp");
            try {
                try (var c = db.connectExisting();
                     var ps = c.prepareStatement("VACUUM INTO ?")) {
                    ps.setString(1, staged.toString());
                    ps.execute();
                }
                SnapshotValidator.check(staged);
                force(staged);
                requireSession.run();
                Path verifiedDestination = externalFile(destination);
                requireNoSidecars(verifiedDestination);
                atomicReplace(staged, verifiedDestination);
            } finally {
                removeTemporary(staged);
            }
        }
    }

    /** Validate a private copy. Confirmation is tied to the exact bytes that passed inspection. */
    public Preview inspect(Path selected, Runnable requireSession) throws IOException, SQLException {
        synchronized (db) {
            db.requireAvailable();
            requireSession.run();
            Path source = externalFile(selected);
            requireNoSidecars(source);
            Path staged = Files.createTempFile(db.vaultFile().getParent(), ".shadow-vault-check-", ".tmp");
            try {
                Files.copy(source, staged, REPLACE_EXISTING);
                requireNoSidecars(source);
                SnapshotValidator.check(staged);
                var preview = new Preview(source, Files.size(staged),
                        Files.getLastModifiedTime(source, NOFOLLOW_LINKS).toInstant(), fingerprint(staged));
                requireSession.run();
                return preview;
            } finally {
                removeTemporary(staged);
            }
        }
    }

    private static String fingerprint(Path file) throws IOException {
        try (var in = Files.newInputStream(file)) {
            var hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) >= 0;) hash.update(buffer, 0, n);
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("Cannot verify the selected backup.", e);
        }
    }

    public long restore(Preview selected, Runnable requireSession, Runnable invalidateSession)
            throws IOException, SQLException {
        synchronized (db) {
            db.requireAvailable();
            requireSession.run();
            Path source = externalFile(selected.file());
            requireNoSidecars(source);
            Path live = db.vaultFile().toRealPath();
            requireNoSidecars(live);
            Path incoming = Files.createTempFile(live.getParent(), ".shadow-vault-incoming-", ".tmp");
            Path rollback = null;
            boolean keepRollback = false;
            try {
                Files.copy(source, incoming, REPLACE_EXISTING);
                requireNoSidecars(source);
                if (Files.size(incoming) != selected.size() || !fingerprint(incoming).equals(selected.fingerprint())) {
                    throw new IOException("Backup changed after inspection.");
                }
                SnapshotValidator.check(incoming);
                force(incoming);

                // Every application connection is closed while the Database monitor and file lock are held.
                String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
                rollback = Files.createTempFile(live.getParent(), RECOVERY_PREFIX + stamp + "-", ".db");
                Files.copy(live, rollback, REPLACE_EXISTING);
                force(rollback);
                if (Files.mismatch(live, rollback) != -1) throw new IOException("Could not save the previous vault.");
                requireSession.run();
                try {
                    atomicReplace(incoming, live);
                } catch (IOException installFailed) {
                    throw new IOException("Could not replace the database atomically.", installFailed);
                }
                try {
                    long lockedUntil = installedCheck.check(live);
                    invalidateSession.run();
                    keepRollback = true;
                    return lockedUntil;
                } catch (IOException | SQLException | RuntimeException failure) {
                    try {
                        atomicReplace(rollback, live);
                    } catch (IOException | RuntimeException rollbackFailure) {
                        keepRollback = true;
                        db.disableAfterFailedRollback();
                        invalidateSession.run();
                        throw new RecoveryRequired(rollback, failure, rollbackFailure);
                    }
                    throw new IOException("Restore failed after replacement. The previous vault was restored.", failure);
                }
            } finally {
                removeTemporary(incoming);
                if (!keepRollback && rollback != null) removeTemporary(rollback);
            }
        }
    }

    private Path externalFile(Path selected) throws IOException {
        Path absolute = selected.toAbsolutePath().normalize();
        if (absolute.getFileName() == null) throw new IOException("Choose a file.");
        Path path = absolute.getParent().toRealPath().resolve(absolute.getFileName());
        if (Files.exists(path, NOFOLLOW_LINKS) && !Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            throw new IOException("Choose a regular file.");
        }
        Path live = db.vaultFile().toRealPath();
        Path profile = db.vaultFile().getParent().toRealPath();
        if ((path.getParent().equals(live.getParent()) || path.getParent().equals(profile))
                && ProfileFiles.reserved(path.getFileName().toString())) {
            throw new IOException("Choose a file separate from profile and recovery files.");
        }
        for (String suffix : List.of("", ".lock", "-journal", "-wal", "-shm")) {
            Path reserved = live.resolveSibling(live.getFileName() + suffix);
            Path alias = profile.resolve(db.vaultFile().getFileName() + suffix);
            if (path.equals(reserved) || path.equals(alias)
                    || Files.exists(path) && Files.exists(reserved) && Files.isSameFile(path, reserved)
                    || Files.exists(path) && Files.exists(alias) && Files.isSameFile(path, alias)) {
                throw new IOException("Choose a file separate from the working vault.");
            }
        }
        return path;
    }

    private static void requireNoSidecars(Path path) throws IOException {
        for (String suffix : List.of("-journal", "-wal", "-shm")) {
            if (!Files.notExists(path.resolveSibling(path.getFileName() + suffix), NOFOLLOW_LINKS)) {
                throw new IOException("A SQLite companion file is present or inaccessible.");
            }
        }
    }

    private static void atomicReplace(Path source, Path target) throws IOException {
        Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    private static void force(Path path) throws IOException {
        try (var file = FileChannel.open(path, WRITE)) { file.force(true); }
    }

    private static void removeTemporary(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // An unused staging file may remain. It contains only the database's original data format.
        }
    }
}
