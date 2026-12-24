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

    // At sign-in only the selected external file can be inspected. Replacing the vault
    // still requires the current owner's credentials, including the normal attempt limit.
    public BackupDao.Preview inspectAtSignIn(Path source) throws IOException, SQLException {
        return files.inspect(source, auth::requireLocked);
    }

    public record RestoreResult(AuthService.Status restored, long lockedUntil) {}

    public RestoreResult restoreAtSignIn(BackupDao.Preview source, String username, char[] password)
            throws IOException, SQLException {
        var login = auth.login(username, password);
        if (login.session() == null) return new RestoreResult(null, login.lockedUntil());
        try {
            return new RestoreResult(restore(login.session(), source), 0);
        } finally {
            // A failed restore must also leave the sign-in screen locked.
            if (auth.isCurrent(login.session())) auth.logout();
        }
    }

    public AuthService.Status restore(Session session, BackupDao.Preview source) throws IOException, SQLException {
        if (!session.passwordLogin()) throw new SecurityException("Sign in with your master password to restore.");
        long lockedUntil = files.restore(source, () -> requireCurrent(session), auth::logout);
        if (library != null) library.restored();
        return new AuthService.Status(true, lockedUntil);
    }

    private void requireCurrent(Session session) {
        if (!auth.isCurrent(session)) throw new IllegalStateException("Vault is locked.");
    }
}
