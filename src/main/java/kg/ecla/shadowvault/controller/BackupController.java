package kg.ecla.shadowvault.controller;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import kg.ecla.shadowvault.db.BackupDao;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.AuthService;
import kg.ecla.shadowvault.service.BackupService;

final class BackupController implements AutoCloseable {
    @FunctionalInterface
    interface FilePicker {
        Path choose(Window owner, boolean saving);
    }

    @FXML private Label backupStatus, restoreName, restoreInfo;
    @FXML private javafx.scene.layout.HBox backupActions;
    @FXML private Button createBackup, chooseRestore, closeBackup, cancelRestore, confirmRestore;
    @FXML private VBox restoreConfirmation;
    private final Tasks tasks;
    private final BackupService service;
    private final Session session;
    private final FilePicker picker;
    private final Runnable dismiss;
    private final Consumer<AuthService.Status> restored;
    private final Consumer<BackupDao.RecoveryRequired> recoveryRequired;
    private BackupDao.Preview selected;
    private boolean busy, choosing;

    BackupController(Tasks tasks, BackupService service, Session session, FilePicker picker, Runnable dismiss,
                     Consumer<AuthService.Status> restored, Consumer<BackupDao.RecoveryRequired> recoveryRequired) {
        this.tasks = tasks;
        this.service = service;
        this.session = session;
        this.picker = picker;
        this.dismiss = dismiss;
        this.restored = restored;
        this.recoveryRequired = recoveryRequired;
    }

    static Path chooseFile(Window owner, boolean saving) {
        var chooser = new FileChooser();
        chooser.setTitle(saving ? "Save vault backup" : "Choose vault backup");
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("Vault backups (*.db)", "*.db"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        if (saving) chooser.setInitialFileName("shadow-vault-backup.db");
        var file = saving ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
        return file == null ? null : file.toPath();
    }

    boolean busy() { return busy || choosing; }

    void focus() {
        backupStatus.managedProperty().bind(backupStatus.textProperty().isNotEmpty());
        closeBackup.getParent().managedProperty().bind(closeBackup.visibleProperty());
        createBackup.requestFocus();
    }

    @FXML private void create() {
        Path target = choose(true);
        if (target == null) return;
        working(true);
        status("Creating and checking the backup…", false);
        tasks.run(() -> {
            service.create(session, target);
            return null;
        }, done -> {
            working(false);
            status("Backup saved.", false);
        }, failure -> {
            working(false);
            status("Could not save the backup. Check the file and available space.", true);
        });
    }

    @FXML private void restore() {
        if (!session.passwordLogin()) {
            status("Lock the vault and sign in with your master password before restoring a backup.", true);
            return;
        }
        Path source = choose(false);
        if (source == null) return;
        working(true);
        status("Checking the selected backup…", false);
        tasks.run(() -> service.inspect(session, source), preview -> {
            selected = preview;
            working(false);
            restoreName.setText(preview.file().getFileName().toString());
            restoreInfo.setText(describe(preview));
            status("", false);
            showConfirmation(true);
            cancelRestore.requestFocus();
        }, _ -> {
            working(false);
            status("Cannot read a valid vault backup. Choose another file.", true);
            chooseRestore.requestFocus();
        });
    }

    static String describe(BackupDao.Preview preview) {
        String date = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ENGLISH)
                .withZone(ZoneId.systemDefault()).format(preview.modified());
        return String.format(Locale.ENGLISH, "Modified %s  ·  %,d bytes", date, preview.size());
    }

    private Path choose(boolean saving) {
        try {
            choosing = true;
            return picker.choose(backupStatus.getScene().getWindow(), saving);
        } catch (RuntimeException e) {
            status("Could not open the file picker.", true);
            return null;
        } finally {
            choosing = false;
        }
    }

    @FXML private void confirm() {
        var source = selected;
        if (source == null || busy) return;
        working(true);
        status("Checking and restoring the backup…", false);
        tasks.run(() -> service.restore(session, source), restored, failure -> {
            if (failure instanceof BackupDao.RecoveryRequired recovery) {
                recoveryRequired.accept(recovery);
                return;
            }
            selected = null;
            working(false);
            showConfirmation(false);
            chooseRestore.requestFocus();
            status("Restore failed. Your previous vault is still in use. Check the backup file and available space.", true);
        });
    }

    @FXML private void cancel() {
        if (busy) return;
        selected = null;
        showConfirmation(false);
        chooseRestore.requestFocus();
    }

    @FXML private void closeDialog() {
        if (busy) return;
        if (selected == null) dismiss.run();
        else cancel();
    }

    private void showConfirmation(boolean visible) {
        restoreConfirmation.setVisible(visible);
        restoreConfirmation.setManaged(visible);
        backupActions.setVisible(!visible);
        backupActions.setManaged(!visible);
        closeBackup.setVisible(!visible);
        closeBackup.setManaged(!visible);
        closeBackup.setCancelButton(!visible);
        cancelRestore.setCancelButton(visible);
        if (!visible) {
            restoreName.setText("");
            restoreInfo.setText("");
        }
        createBackup.setDisable(visible);
        chooseRestore.setDisable(visible);
    }

    private void working(boolean value) {
        busy = value;
        createBackup.setDisable(value || selected != null);
        chooseRestore.setDisable(value || selected != null);
        confirmRestore.setDisable(value);
        cancelRestore.setDisable(value);
        closeBackup.setDisable(value);
    }

    private void status(String message, boolean error) {
        backupStatus.setText(message);
        backupStatus.getStyleClass().removeAll("error", "muted");
        backupStatus.getStyleClass().add(error ? "error" : "muted");
    }

    @Override public void close() {
        selected = null;
        tasks.close();
    }
}
