package kg.ecla.shadowvault.controller;

import java.util.UUID;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.geometry.Pos;
import javafx.css.PseudoClass;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.NoteData;

final class DetailsController {
    @FXML private Label title, website, category, password, login, note, detailsHeading, noteLabel, copyStatus;
    @FXML private Label detailBadge, websiteLabel, loginLabel, passwordLabel;
    @FXML private VBox credentials, recordTitle;
    @FXML private HBox identity, detailActions, detailToolbar;
    @FXML private javafx.scene.control.MenuItem delete;
    @FXML private Button openWebsite, reveal, close, edit, copyWebsite, copyLogin, copySaved, detailStar;
    private final VaultController vault;
    private final UUID id;
    private final boolean inDialog;
    private EntryData data;
    private boolean glassFields;
    private int fieldThreshold;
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
        for (Button button : new Button[]{copyWebsite, copyLogin, copySaved}) {
            button.setGraphic(Glyph.COPY.icon());
            button.setTooltip(new Tooltip(button.getAccessibleText()));
        }
        openWebsite.setGraphic(Glyph.EXTERNAL.icon());
        showAction(openWebsite, kg.ecla.shadowvault.service.VaultService.websiteUri(data.website()).isPresent());
        showAction(copyWebsite, !data.website().isBlank());
        showAction(copyLogin, !data.login().isEmpty());
        showAction(copySaved, !data.password().isEmpty());
        showAction(reveal, !data.password().isEmpty());
        if (data instanceof NoteData) {
            credentials.setManaged(false);
            credentials.setVisible(false);
            detailsHeading.setText("Secure note");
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
        String content = data.note();
        if (data instanceof NoteData) content = notePreview(content);
        note.setText(content.isEmpty() ? "—" : content);
        close.setVisible(inDialog);
        close.setManaged(inDialog);
        close.setCancelButton(inDialog);
        credentials.widthProperty().addListener(_ -> layoutFields());
        appearance(vault.preferences());
    }

    void appearance(Preferences p) {
        boolean glass = p.theme() == Preferences.Theme.GLASS;
        fieldThreshold = p.largeText() ? 475 : 400;
        glassFields = glass;
        layoutFields();
        if (glass == (detailBadge.getParent() == recordTitle)) return;
        if (glass) {
            identity.getChildren().remove(detailBadge);
            recordTitle.getChildren().addFirst(detailBadge);
            detailToolbar.getChildren().add(detailToolbar.getChildren().indexOf(close), detailActions);
        } else {
            recordTitle.getChildren().remove(detailBadge);
            identity.getChildren().addFirst(detailBadge);
            detailToolbar.getChildren().remove(detailActions);
            ((VBox) detailToolbar.getParent()).getChildren().add(detailActions);
        }
    }

    // Keep the same controls, reveal timer and copy actions across a resize.
    private void layoutFields() {
        boolean inline = glassFields && credentials.getWidth() >= fieldThreshold;
        if (inline == (login.getParent() instanceof HBox)) return;
        credentials.pseudoClassStateChanged(PseudoClass.getPseudoClass("inline"), inline);
        alignField(websiteLabel, website, inline);
        alignField(loginLabel, login, inline);
        alignField(passwordLabel, password, inline);
    }

    private static void alignField(Label caption, Label value, boolean inline) {
        var line = (HBox) caption.getParent();
        var field = (VBox) line.getParent();
        if (inline) {
            field.getChildren().remove(value);
            line.getChildren().add(1, value);
        } else {
            line.getChildren().remove(value);
            field.getChildren().add(value);
        }
        value.setMinWidth(0);
        value.setMaxWidth(Double.MAX_VALUE);
        value.setAlignment(inline ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        value.setTextAlignment(inline ? javafx.scene.text.TextAlignment.RIGHT : javafx.scene.text.TextAlignment.LEFT);
        caption.setMinWidth(Label.USE_PREF_SIZE);
        HBox.setHgrow(value, Priority.ALWAYS);
    }

    // Align a title with the unindented body only in the read-only view.
    // The editor always receives the original text, including spaces and newlines.
    static String notePreview(String text) {
        int first = 0;
        while (first < text.length() && (text.charAt(first) == ' ' || text.charAt(first) == '\t')) first++;
        if (first == 0 || first == text.length() || Character.isWhitespace(text.charAt(first))) return text;
        var next = text.lines().skip(1).filter(line -> !line.isBlank()).findFirst();
        return next.isPresent() && !Character.isWhitespace(next.get().charAt(0)) ? text.substring(first) : text;
    }

    @FXML private void reveal() {
        timer.toggle(vault.preferences().revealSeconds());
        displayPassword();
    }

    private void displayPassword() {
        password.setText(data.password().isEmpty() ? "—" : timer.shown() ? data.password() : "••••••••••");
    }

    void updateStar() { ItemCells.star(detailStar, vault.favorite(id)); }
    @FXML private void toggleFavorite() { vault.toggleFavorite(id); }

    @FXML private void dismiss() { vault.dismiss(); }
    @FXML private void edit() { vault.edit(id, data); }
    @FXML private void delete() { vault.confirmDelete(id, data instanceof NoteData); }
    private static void showAction(Button action, boolean visible) {
        action.setVisible(visible);
        action.setManaged(visible);
    }

    @FXML private void openWebsite() {
        if (data != null) vault.openWebsite(data.website());
    }

    @FXML private void copyWebsite() {
        if (data != null && !data.website().isEmpty()) feedback(copyWebsite, vault.copyPassword(data.website()));
    }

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
        copyWebsite.setGraphic(Glyph.COPY.icon());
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
        website.setText("");
        note.setText("");
    }
}
