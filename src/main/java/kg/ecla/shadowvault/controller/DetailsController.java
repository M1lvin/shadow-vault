package kg.ecla.shadowvault.controller;

import java.util.UUID;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.NoteData;

final class DetailsController {
    @FXML private Label title, website, category, password, login, note, detailsHeading, noteLabel, copyStatus;
    @FXML private Label detailBadge, websiteLabel, loginLabel, passwordLabel;
    @FXML private VBox credentials;
    @FXML private Button reveal, close, edit, delete, copyLogin, copySaved, detailStar;
    private final VaultController vault;
    private final UUID id;
    private final boolean inDialog;
    private EntryData data;
    private RevealTimer timer;
    private final javafx.animation.PauseTransition copied =
            new javafx.animation.PauseTransition(javafx.util.Duration.seconds(2));

    DetailsController(VaultController vault, UUID id, EntryData data, boolean inDialog) {
        this.vault = vault;
        this.id = id;
        this.inDialog = inDialog;
        this.data = data;
    }

    @FXML private void initialize() {
        timer = new RevealTimer(reveal, this::displayPassword);
        ItemCells.itemBadge(detailBadge, data.title(), data instanceof NoteData);
        websiteLabel.setGraphic(Glyph.GLOBE.icon());
        loginLabel.setGraphic(Glyph.PERSON.icon());
        passwordLabel.setGraphic(Glyph.KEY.icon());
        noteLabel.setGraphic(Glyph.PAPER.icon());
        edit.setGraphic(Glyph.EDIT.icon());
        delete.setGraphic(Glyph.DELETE.icon());
        for (Button button : new Button[]{copyLogin, copySaved}) {
            button.setGraphic(Glyph.COPY.icon());
            button.setTooltip(new Tooltip(button.getAccessibleText()));
        }
        copyLogin.setDisable(data.login().isEmpty());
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
        ItemCells.tag(category, data.category(), vault.style(data.category()));
        updateStar();
        displayPassword();
        copyStatus.managedProperty().bind(copyStatus.textProperty().isNotEmpty());
        login.setText(data.login());
        note.setText(data.note().isEmpty() ? "—" : data.note());
        close.setVisible(inDialog);
        close.setManaged(inDialog);
        close.setCancelButton(inDialog);
    }

    @FXML private void reveal() {
        timer.toggle(vault.preferences().revealSeconds());
        displayPassword();
    }

    private void displayPassword() {
        password.setText(timer.shown() ? data.password() : "••••••••••");
    }

    void updateStar() { ItemCells.star(detailStar, vault.favorite(id)); }
    @FXML private void toggleFavorite() { vault.toggleFavorite(id); }

    @FXML private void dismiss() { vault.dismiss(); }
    @FXML private void edit() { vault.edit(id, data); }
    @FXML private void delete() { vault.confirmDelete(id, data instanceof NoteData); }
    @FXML private void copyLogin() {
        if (data != null && !data.login().isEmpty()) feedback(copyLogin, vault.copyPassword(data.login()));
    }

    @FXML private void copy() {
        if (data != null && !(data instanceof NoteData)) {
            feedback(copySaved, data.password().isEmpty() ? "This login has no password."
                    : vault.copyPassword(data.password()));
        }
    }

    private void feedback(Button source, String message) {
        copied.stop();
        copySaved.setGraphic(Glyph.COPY.icon());
        copyLogin.setGraphic(Glyph.COPY.icon());
        boolean success = message.startsWith("Copied.");
        copyStatus.setText(message);
        copyStatus.setGraphic(success ? Glyph.CHECK.icon() : Glyph.ALERT.icon());
        if (success) {
            source.setGraphic(Glyph.CHECK.icon());
            Appearance.enter(source.getGraphic(), vault.preferences().motion(), 0, 3);
            copied.setOnFinished(_ -> {
                source.setGraphic(Glyph.COPY.icon());
                copyStatus.setText("");
                copyStatus.setGraphic(null);
            });
            copied.playFromStart();
        }
    }

    void focusClose() { close.requestFocus(); }

    void clear() {
        copied.stop();
        timer.stop();
        data = null;
        password.setText("");
        login.setText("");
        note.setText("");
    }
}
