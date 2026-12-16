package kg.ecla.shadowvault.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.NoteData;

final class DetailsController {
    @FXML private Label title, website, category, password, login, note, detailsHeading, noteLabel;
    @FXML private VBox credentials;
    @FXML private Button reveal, close, edit;
    private final VaultController vault;
    private EntryData data;
    private boolean shown;

    DetailsController(VaultController vault, EntryData data) {
        this.vault = vault;
        this.data = data;
    }

    @FXML private void initialize() {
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
        login.setText(data.login());
        note.setText(data.note().isEmpty() ? "—" : data.note());
        close.setVisible(vault.narrow());
        close.setManaged(vault.narrow());
        close.setCancelButton(vault.narrow());
    }

    @FXML private void reveal() {
        shown = !shown;
        password.setText(shown ? data.password() : "••••••••••");
        reveal.setText(shown ? "Hide" : "Show");
    }

    @FXML private void dismiss() { vault.dismiss(); }
    @FXML private void edit() { vault.edit(data); }
    @FXML private void delete() { vault.confirmDelete(); }

    void clear() {
        data = null;
        password.setText("");
        login.setText("");
        note.setText("");
    }
}
