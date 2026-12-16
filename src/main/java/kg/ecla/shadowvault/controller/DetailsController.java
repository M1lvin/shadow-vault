package kg.ecla.shadowvault.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import kg.ecla.shadowvault.model.LoginData;

final class DetailsController {
    @FXML private Label title, website, category, password, login, note;
    @FXML private Button reveal, close;
    private final VaultController vault;
    private LoginData data;
    private boolean shown;

    DetailsController(VaultController vault, LoginData data) {
        this.vault = vault;
        this.data = data;
    }

    @FXML private void initialize() {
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
