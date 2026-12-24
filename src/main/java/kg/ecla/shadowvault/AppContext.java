package kg.ecla.shadowvault;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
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
import kg.ecla.shadowvault.db.ProfileFiles;
import kg.ecla.shadowvault.db.UserDao;
import kg.ecla.shadowvault.security.PasswordHasher;
import kg.ecla.shadowvault.service.AuthService;
import kg.ecla.shadowvault.service.GoogleDriveFactor;
import kg.ecla.shadowvault.service.UnlockFactor;
import kg.ecla.shadowvault.service.PreferenceStore;
import kg.ecla.shadowvault.service.DashboardStore;
import kg.ecla.shadowvault.service.WorkspaceStore;
import kg.ecla.shadowvault.service.LibraryStore;
import kg.ecla.shadowvault.service.BackupService;
import kg.ecla.shadowvault.service.VaultService;

public final class AppContext implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("vault-worker").factory());
    private final Database db;
    private final Path profile;
    public final GoogleDriveFactor google;
    private final Path tourMarker;
    private volatile boolean tourComplete;
    public final Clock clock;
    public final AuthService auth;
    public final VaultService vault;
    public final BackupService backup;
    public final SidebarPins sidebarPins;
    public final PreferenceStore preferences;
    public final DashboardStore dashboard;
    public final WorkspaceStore workspace;
    public final LibraryStore library;

    public AppContext(Path path, Clock clock) {
        this.clock = clock;
        db = new Database(path);
        profile = path.toAbsolutePath().getParent();
        google = new GoogleDriveFactor(profile);
        tourMarker = profile.resolve(ProfileFiles.TOUR);
        sidebarPins = new SidebarPins(profile.resolve(ProfileFiles.PINS), worker);
        library = new LibraryStore(profile.resolve(ProfileFiles.LIBRARY));
        workspace = new WorkspaceStore(profile.resolve(".shadow-vault-workspace-v1"));
        dashboard = new DashboardStore(profile.resolve(ProfileFiles.DASHBOARD));
        preferences = new PreferenceStore(profile.resolve(ProfileFiles.PREFERENCES));
        auth = new AuthService(db, new UserDao(), new PasswordHasher(), clock);
        vault = new VaultService(db, new EntryDao(), new CategoryDao(), auth, clock);
        backup = new BackupService(new BackupDao(db), auth, library, clock);
    }

    public UnlockFactor keyFile(Path file) { return UnlockFactor.file(file, profile); }

    public AuthService.Status initialize() throws IOException, java.sql.SQLException {
        db.open();
        tourComplete = Files.isRegularFile(tourMarker);
        sidebarPins.load();
        library.load();
        preferences.load();
        dashboard.load();
        workspace.load();
        return auth.status();
    }

    public boolean needsTour() { return !tourComplete; }

    public void completeTour() {
        if (tourComplete) return;
        tourComplete = true;
        worker.execute(() -> {
            try {
                Files.createFile(tourMarker);
            } catch (FileAlreadyExistsException ignored) {
                // A previous completion already saved the preference.
            } catch (IOException e) {
                System.err.println("Could not save the quick tour preference.");
            }
        });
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
