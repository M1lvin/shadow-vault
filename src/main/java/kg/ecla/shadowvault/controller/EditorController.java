package kg.ecla.shadowvault.controller;

import java.util.List;
import java.util.Map;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.service.ValidationException;
import kg.ecla.shadowvault.service.VaultService;

final class EditorController {
    @FXML private VBox editor, loginFields;
    @FXML private TextField title, website, login;
    @FXML private PasswordField password;
    @FXML private TextArea note;
    @FXML private ComboBox<Category> category;
    @FXML private Label heading, message, noteLabel, length, privacy;
    @FXML private Button save, cancel, generatorButton;
    private Map<String, Control> fields;
    private final VaultController vault;
    private final List<Category> choices;
    private final Category selected;
    private EntryData initial;
    private final boolean secureNote;
    private final boolean editing;

    EditorController(VaultController vault, List<Category> choices, Category selected, EntryData initial,
                     EntryType type) {
        this.vault = vault;
        this.choices = choices;
        this.selected = selected;
        this.initial = initial;
        editing = initial != null;
        secureNote = type == EntryType.NOTE;
    }

    @FXML private void initialize() {
        fields = Map.of("title", title, "login", login, "password", password, "website", website,
                "note", note, "category", category);
        Forms.clearOnEdit(fields, message);
        Forms.multilineKeys(note, secureNote ? category : password, cancel, save);
        heading.setText(editing ? "Edit item" : "New item");
        loginFields.setVisible(!secureNote);
        loginFields.setManaged(!secureNote);
        privacy.setVisible(secureNote);
        privacy.setManaged(secureNote);
        if (secureNote) {
            heading.setText(editing ? "Edit note" : "New secure note");
            title.setPromptText("Note title");
            noteLabel.setText("Content");
            note.setAccessibleText("Note content");
            note.setPromptText("Write your note here…");
            note.getStyleClass().add("note-editor");
            save.setText("Save note");
        }
        length.textProperty().bind(note.lengthProperty().asString().concat(" / " + VaultService.NOTE_LIMIT));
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
            EntryData draft = secureNote
                    ? new NoteData(title.getText(), category.getValue(), note.getText())
                    : new LoginData(title.getText(), website.getText(), category.getValue(),
                            login.getText(), password.getText(), note.getText());
            var data = VaultService.validate(draft);
            editor.setDisable(true);
            save.setText("Saving…");
            vault.save(data, editing);
        } catch (ValidationException e) {
            failed(e);
        }
    }

    void failed(Exception e) {
        editor.setDisable(false);
        save.setText(secureNote ? "Save note" : "Save item");
        Forms.error(fields, message, e);
    }

    @FXML private void cancel() { vault.dismiss(); }

    @FXML private void generator() { vault.generateFor(this); }

    void usePassword(String value) { password.setText(value); }

    void focusPassword() {
        password.requestFocus();
        password.selectAll();
    }

    void focusGenerator() { generatorButton.requestFocus(); }

    void clear() {
        title.setText("");
        website.setText("");
        login.setText("");
        password.setText("");
        note.setText("");
    }
}
