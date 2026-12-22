package kg.ecla.shadowvault.db;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

public final class Database implements AutoCloseable {
    @FunctionalInterface
    public interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    public static final class AlreadyOpen extends IOException {
        AlreadyOpen() { super("This vault is already open. Close the other window and try again."); }
    }

    private final Path file;
    private FileChannel lockChannel;
    private boolean unavailable;

    public Database(Path file) {
        this.file = file.toAbsolutePath().normalize();
    }

    public synchronized void open() throws IOException, SQLException {
        if (lockChannel != null) throw new AlreadyOpen();
        if (unavailable) throw new IOException("Vault recovery is required.");
        Files.createDirectories(file.getParent());
        var channel = FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"), CREATE, WRITE);
        try {
            try {
                if (channel.tryLock() == null) throw new AlreadyOpen();
            } catch (OverlappingFileLockException ex) {
                throw new AlreadyOpen();
            }
            lockChannel = channel;
            boolean fresh = Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS);
            if (!fresh && Files.size(file) == 0) throw new SQLException("Empty vault file.");
            transaction(c -> {
                SchemaMigrator.migrate(c);
                return null;
            }, fresh);
        } catch (IOException | SQLException | RuntimeException e) {
            lockChannel = null;
            try { channel.close(); } catch (IOException other) { e.addSuppressed(other); }
            throw e;
        }
    }

    // Only the first open of a new vault may create a file.
    Connection connectExisting() throws SQLException {
        requireAvailable();
        return DriverManager.getConnection("jdbc:sqlite:" + file.toUri() + "?mode=rw");
    }

    // DAOs borrow the connection only for the duration of this callback.
    public synchronized <T> T transaction(Work<T> work) throws SQLException {
        return transaction(work, false);
    }

    private <T> T transaction(Work<T> work, boolean fresh) throws SQLException {
        try (Connection c = fresh ? DriverManager.getConnection("jdbc:sqlite:" + file.toUri()) : connectExisting()) {
            execute(c, "PRAGMA busy_timeout = 5000");
            execute(c, "PRAGMA foreign_keys = ON");
            try (var ps = c.prepareStatement("PRAGMA journal_mode = DELETE");
                 var rs = ps.executeQuery()) {
                if (!rs.next() || !"delete".equalsIgnoreCase(rs.getString(1))) {
                    throw new SQLException("Cannot select DELETE journaling.");
                }
            }
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                try { c.rollback(); } catch (SQLException other) { e.addSuppressed(other); }
                throw e;
            }
        }
    }

    void requireAvailable() {
        if (lockChannel == null || unavailable) throw new IllegalStateException("Database is unavailable.");
    }

    Path vaultFile() { return file; }

    void disableAfterFailedRollback() { unavailable = true; }

    static void execute(Connection c, String staticSql) throws SQLException {
        try (var ps = c.prepareStatement(staticSql)) {
            ps.execute();
        }
    }

    static void requireOne(int changed) throws SQLException {
        if (changed != 1) throw new SQLException("Expected exactly one changed row.");
    }

    @Override
    public synchronized void close() throws IOException {
        if (lockChannel != null) lockChannel.close();
        lockChannel = null;
    }
}
