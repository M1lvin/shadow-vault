package kg.ecla.shadowvault;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.db.CategoryDao;
import kg.ecla.shadowvault.db.EntryDao;
import kg.ecla.shadowvault.db.UserDao;
import kg.ecla.shadowvault.security.PasswordHasher;
import kg.ecla.shadowvault.service.AuthService;
import kg.ecla.shadowvault.service.BackupService;
import kg.ecla.shadowvault.service.VaultService;

public final class AppContext implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("vault-worker").factory());
    private final Database db;
    public final Clock clock;
    public final AuthService auth;
    public final VaultService vault;
    public final BackupService backup;

    public AppContext(Path path, Clock clock) {
        this.clock = clock;
        db = new Database(path);
        auth = new AuthService(db, new UserDao(), new PasswordHasher(), clock);
        vault = new VaultService(db, new EntryDao(), new CategoryDao(), auth, clock);
        backup = new BackupService(new BackupDao(db), auth);
    }

    public AuthService.Status initialize() throws IOException, java.sql.SQLException {
        db.open();
        return auth.status();
    }

    public Future<?> submit(Runnable job) {
        return worker.submit(job);
    }

    public boolean awaitClosed(long seconds) throws InterruptedException {
        return worker.awaitTermination(seconds, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        auth.logout();
        worker.execute(() -> {
            auth.logout(); // Also discard a login that was already queued at shutdown.
            try {
                db.close();
            } catch (IOException e) {
                System.err.println("Could not release the vault lock cleanly.");
            }
        });
        worker.shutdown();
    }
}
