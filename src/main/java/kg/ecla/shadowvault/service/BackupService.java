package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.security.Session;

public final class BackupService {
    private final BackupDao files;
    private final AuthService auth;
    private final LibraryStore library;
    private final Clock clock;

    public BackupService(BackupDao files, AuthService auth) {
        this(files, auth, null, Clock.systemDefaultZone());
    }

    public BackupService(BackupDao files, AuthService auth, LibraryStore library, Clock clock) {
        this.files = files;
        this.auth = auth;
        this.library = library;
        this.clock = clock;
    }

    public void create(Session session, Path destination) throws IOException, SQLException {
        files.create(destination, () -> requireCurrent(session));
        if (library != null) library.backedUp(LocalDate.now(clock));
    }

    public AuthService.Status restore(Session session, Path source) throws IOException, SQLException {
        return restore(session, inspect(session, source));
    }

    public BackupDao.Preview inspect(Session session, Path source) throws IOException, SQLException {
        return files.inspect(source, () -> requireCurrent(session));
    }

    public AuthService.Status restore(Session session, BackupDao.Preview source) throws IOException, SQLException {
        long lockedUntil = files.restore(source, () -> requireCurrent(session), auth::logout);
        if (library != null) library.restored();
        return new AuthService.Status(true, lockedUntil);
    }

    private void requireCurrent(Session session) {
        if (!auth.isCurrent(session)) throw new IllegalStateException("Vault is locked.");
    }
}
