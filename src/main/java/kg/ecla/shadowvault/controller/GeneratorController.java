package kg.ecla.shadowvault.controller;

import java.util.EnumSet;
import java.util.Map;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.service.PasswordGenerator;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;

final class GeneratorController implements AutoCloseable {
    @FXML private TextField generatorLength;
    @FXML private CheckBox upper, lower, digits, symbols;
    @FXML private Label generated, generatorStatus;
    @FXML private Button generate, toggleGenerated, copyGenerated, useGenerated, closeGenerator;
    private final Tasks tasks;
    private final PasswordClipboard clipboard;
    private final Consumer<String> use;
    private final Runnable dismiss;
    private String password;
    private boolean shown;
    private Preferences prefs;
    private final javafx.animation.PauseTransition hide = new javafx.animation.PauseTransition();

    GeneratorController(Tasks tasks, PasswordClipboard clipboard, Preferences prefs, Consumer<String> use, Runnable dismiss) {
        this.prefs = prefs;
        this.tasks = tasks;
        this.clipboard = clipboard;
        this.use = use;
        this.dismiss = dismiss;
    }

    void apply(Preferences next) {
        if (prefs.length() != next.length() || !prefs.groups().equals(next.groups())) {
            syncDefaults(next);
        }
        prefs = next;
        hide.stop();
        shown = false;
        display();
        hide.setDuration(javafx.util.Duration.seconds(next.revealSeconds()));
    }

    private void syncDefaults(Preferences value) {
        generatorLength.setText(Integer.toString(value.length()));
        Map.of(Group.UPPER, upper, Group.LOWER, lower, Group.DIGITS, digits, Group.SYMBOLS, symbols)
                .forEach((group, box) -> box.setSelected(value.groups().contains(group)));
    }

    @FXML private void initialize() {
        syncDefaults(prefs);
        hide.setDuration(javafx.util.Duration.seconds(prefs.revealSeconds()));
        hide.setOnFinished(e -> { shown = false; display(); });
        useGenerated.setVisible(use != null);
        useGenerated.setManaged(use != null);
        closeGenerator.setVisible(use != null);
        closeGenerator.setManaged(use != null);
        generate.setDefaultButton(use != null);
        symbols.setTooltip(new Tooltip(Group.SYMBOLS.alphabet()));
        generatorLength.setOnAction(event -> {
            if (!generate.isDisabled()) generate();
            event.consume();
        });
        display();
    }

    void focus() { generatorLength.requestFocus(); }

    @FXML private void generate() {
        hide.stop();
        password = null;
        shown = false;
        display();
        int length;
        try {
            length = Integer.parseInt(generatorLength.getText().strip());
        } catch (NumberFormatException e) {
            message("Enter a length from 8 to 64.", true);
            generatorLength.requestFocus();
            return;
        }
        if (length < 8 || length > 64) {
            message("Enter a length from 8 to 64.", true);
            generatorLength.requestFocus();
            return;
        }
        var groups = EnumSet.noneOf(Group.class);
        Map.of(Group.UPPER, upper, Group.LOWER, lower, Group.DIGITS, digits, Group.SYMBOLS, symbols)
                .forEach((group, box) -> { if (box.isSelected()) groups.add(group); });
        if (groups.isEmpty()) {
            message("Select at least one character group.", true);
            upper.requestFocus();
            return;
        }
        generate.setDisable(true);
        message("Generating…", false);
        tasks.run(() -> PasswordGenerator.generate(length, groups), value -> {
            password = value;
            generate.setDisable(false);
            display();
            message("Password generated.", false);
        }, error -> {
            generate.setDisable(false);
            message("Could not generate a password. Try again.", true);
        }, true);
    }

    private void message(String text, boolean error) {
        generatorStatus.getStyleClass().remove("error");
        if (error) generatorStatus.getStyleClass().add("error");
        generatorStatus.setText(text);
    }

    private void display() {
        boolean available = password != null;
        generated.setText(available ? (shown ? password : "•".repeat(Math.min(24, password.length()))) : "No password yet");
        toggleGenerated.setText(shown ? "Hide" : "Show");
        toggleGenerated.setDisable(!available);
        copyGenerated.setDisable(!available);
        useGenerated.setDisable(!available);
    }

    @FXML private void toggle() {
        shown = !shown;
        if (shown) hide.playFromStart();
        else hide.stop();
        display();
    }

    @FXML private void copy() {
        if (password != null) message(clipboard.copy(password), false);
    }

    @FXML private void use() {
        if (password != null && use != null) {
            use.accept(password);
            dismiss.run();
        }
    }

    @FXML private void dismiss() { dismiss.run(); }

    @Override public void close() {
        tasks.close();
        hide.stop();
        password = null;
        shown = false;
        if (generated != null) display();
    }
}
