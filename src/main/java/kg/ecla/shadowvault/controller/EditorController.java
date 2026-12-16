package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.Map;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.service.ValidationException;
import kg.ecla.shadowvault.service.VaultService;

final class EditorController {
    @FXML private VBox editor;
    @FXML private TextField title, website, login;
    @FXML private PasswordField password;
    @FXML private TextArea note;
    @FXML private ComboBox<Category> category;
    @FXML private Label heading, message;
    @FXML private Button save;
    private Map<String, Control> fields;
    private final VaultController vault;
    private final List<Category> choices;
    private final Category selected;
    private LoginData initial;
    private final boolean editing;

    EditorController(VaultController vault, List<Category> choices, Category selected, LoginData initial) {
        this.vault = vault;
        this.choices = choices;
        this.selected = selected;
        this.initial = initial;
        editing = initial != null;
    }

    @FXML private void initialize() {
        fields = Map.of("title", title, "login", login, "password", password, "website", website,
                "note", note, "category", category);
        heading.setText(editing ? "Edit item" : "New item");
        category.getItems().setAll(choices);
        category.setValue(Category.ALL.equals(selected) ? Category.NONE : selected);
        if (editing) {
            title.setText(initial.title());
            website.setText(initial.website());
            login.setText(initial.login());
            password.setText(initial.password());
            category.setValue(initial.category());
            note.setText(initial.note());
            initial = null;
        }
    }

    @FXML private void save() {
        if (editor.isDisabled()) return;
        Forms.reset(fields, message);
        try {
            var data = VaultService.validate(new LoginData(title.getText(), website.getText(),
                    category.getValue(), login.getText(), password.getText(), note.getText()));
            editor.setDisable(true);
            save.setText("Saving…");
            vault.save(data, editing);
        } catch (ValidationException e) {
            failed(e);
        }
    }

    void failed(Exception e) {
        editor.setDisable(false);
        save.setText("Save item");
        Forms.error(fields, message, e);
    }

    @FXML private void cancel() { vault.dismiss(); }

    void clear() {
        title.setText("");
        website.setText("");
        login.setText("");
        password.setText("");
        note.setText("");
    }
}
