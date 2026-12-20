package kg.ecla.shadowvault.controller;

import java.util.UUID;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.NoteData;

final class DetailsController {
    @FXML private Label title, website, category, password, login, note, detailsHeading, noteLabel, copyStatus;
    @FXML private VBox credentials;
    @FXML private Button reveal, close, edit;
    private final VaultController vault;
    private final UUID id;
    private final boolean inDialog;
    private EntryData data;
    private boolean shown;
    private final javafx.animation.PauseTransition hide = new javafx.animation.PauseTransition();

    DetailsController(VaultController vault, UUID id, EntryData data, boolean inDialog) {
        this.vault = vault;
        this.id = id;
        this.inDialog = inDialog;
        this.data = data;
    }

    @FXML private void initialize() {
        hide.setDuration(javafx.util.Duration.seconds(vault.preferences().revealSeconds()));
        hide.setOnFinished(e -> { if (shown && data != null) reveal(); });
        if (data instanceof NoteData) {
            credentials.setManaged(false);
            credentials.setVisible(false);
            detailsHeading.setText("SECURE NOTE");
            noteLabel.setText("Content");
            note.getStyleClass().add("note-body");
            edit.setText("Edit note");
        }
        title.setText(data.title());
        website.setText(data.website().isEmpty() ? "—" : data.website());
        category.setText(data.category().name());
        password.setText("••••••••••");
        copyStatus.managedProperty().bind(copyStatus.textProperty().isNotEmpty());
        login.setText(data.login());
        note.setText(data.note().isEmpty() ? "—" : data.note());
        close.setVisible(inDialog);
        close.setManaged(inDialog);
        close.setCancelButton(inDialog);
    }

    @FXML private void reveal() {
        shown = !shown;
        if (shown) hide.playFromStart();
        else hide.stop();
        password.setText(shown ? data.password() : "••••••••••");
        reveal.setText(shown ? "Hide" : "Show");
    }

    @FXML private void dismiss() { vault.dismiss(); }
    @FXML private void edit() { vault.edit(id, data); }
    @FXML private void delete() { vault.confirmDelete(id, data instanceof NoteData); }
    @FXML private void copyLogin() {
        if (data != null && !data.login().isEmpty()) copyStatus.setText(vault.copyPassword(data.login()));
    }

    @FXML private void copy() {
        if (data != null && !(data instanceof NoteData)) {
            copyStatus.setText(data.password().isEmpty() ? "This login has no password."
                    : vault.copyPassword(data.password()));
        }
    }

    void focusClose() { close.requestFocus(); }

    void clear() {
        hide.stop();
        data = null;
        password.setText("");
        login.setText("");
        note.setText("");
    }
}
