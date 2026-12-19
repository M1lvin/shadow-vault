package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.security.Session;

public final class BackupService {
    private final BackupDao files;
    private final AuthService auth;

    public BackupService(BackupDao files, AuthService auth) {
        this.files = files;
        this.auth = auth;
    }

    public void create(Session session, Path destination) throws IOException, SQLException {
        files.create(destination, () -> requireCurrent(session));
    }

    public AuthService.Status restore(Session session, Path source) throws IOException, SQLException {
        long lockedUntil = files.restore(source, () -> requireCurrent(session), auth::logout);
        return new AuthService.Status(true, lockedUntil);
    }

    private void requireCurrent(Session session) {
        if (!auth.isCurrent(session)) throw new IllegalStateException("Vault is locked.");
    }
}
