package kg.ecla.shadowvault.db;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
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
            requireNoSidecars(destination);
            Path staged = Files.createTempFile(destination.getParent(), ".shadow-vault-backup-", ".tmp");
            try {
                try (var c = DriverManager.getConnection("jdbc:sqlite:" + db.vaultFile().toUri());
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

    public long restore(Path selected, Runnable requireSession, Runnable invalidateSession)
            throws IOException, SQLException {
        synchronized (db) {
            db.requireAvailable();
            requireSession.run();
            Path source = externalFile(selected);
            requireNoSidecars(source);
            Path live = db.vaultFile().toRealPath();
            requireNoSidecars(live);
            Path incoming = Files.createTempFile(live.getParent(), ".shadow-vault-incoming-", ".tmp");
            Path rollback = null;
            boolean keepRollback = false;
            try {
                Files.copy(source, incoming, REPLACE_EXISTING);
                requireNoSidecars(source);
                SnapshotValidator.check(incoming);
                force(incoming);

                // Every application connection is closed while the Database monitor and file lock are held.
                rollback = Files.createTempFile(live.getParent(), ".shadow-vault-rollback-", ".bak");
                Files.copy(live, rollback, REPLACE_EXISTING);
                force(rollback);
                requireSession.run();
                try {
                    atomicReplace(incoming, live);
                } catch (IOException installFailed) {
                    throw new IOException("Could not replace the database atomically.", installFailed);
                }
                try {
                    long lockedUntil = installedCheck.check(live);
                    invalidateSession.run();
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
        for (String suffix : List.of("", ".lock", "-journal", "-wal", "-shm")) {
            Path reserved = live.resolveSibling(live.getFileName() + suffix);
            Path alias = db.vaultFile().getParent().toRealPath().resolve(db.vaultFile().getFileName() + suffix);
            if (path.equals(reserved) || path.equals(alias)
                    || Files.exists(path) && Files.exists(reserved) && Files.isSameFile(path, reserved)
                    || Files.exists(path) && Files.exists(alias) && Files.isSameFile(path, alias)) {
                throw new IOException("Choose a file separate from the working vault.");
            }
        }
        if (path.getParent().equals(live.getParent())
                && path.getFileName().toString().startsWith(".shadow-vault-")) {
            throw new IOException("Choose a file outside the restore staging area.");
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
