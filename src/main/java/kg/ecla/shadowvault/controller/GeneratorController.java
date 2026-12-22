package kg.ecla.shadowvault.controller;

import java.util.EnumSet;
import java.util.Map;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.service.PasswordGenerator;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;

final class GeneratorController implements AutoCloseable {
    @FXML private TextField generatorLength;
    @FXML private CheckBox upper, lower, digits, symbols, excludeSimilar;
    @FXML private Slider lengthSlider;
    @FXML private Label entropy;
    private boolean syncing;
    @FXML private Label generatorTitle, generated, generatorStatus;
    @FXML private HBox quickLengths;
    @FXML private Button generate, toggleGenerated, copyGenerated, useGenerated, closeGenerator;
    private final Tasks tasks;
    private final PasswordClipboard clipboard;
    private final Consumer<String> use;
    private final Runnable dismiss;
    private String password;
    private Runnable cancelGeneration;
    private RevealTimer timer;
    private Preferences prefs;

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
        conceal();
    }

    void conceal() {
        timer.stop();
        display();
    }

    private void syncDefaults(Preferences value) {
        generatorLength.setText(Integer.toString(value.length()));
        Map.of(Group.UPPER, upper, Group.LOWER, lower, Group.DIGITS, digits, Group.SYMBOLS, symbols)
                .forEach((group, box) -> box.setSelected(value.groups().contains(group)));
    }

    @FXML private void initialize() {
        syncDefaults(prefs);
        timer = new RevealTimer(toggleGenerated, this::display);
        lengthSlider.setValue(prefs.length());
        lengthSlider.valueProperty().addListener((_, _, value) -> {
            if (!syncing) generatorLength.setText(Long.toString(Math.round(value.doubleValue())));
        });
        generatorLength.textProperty().addListener((_, _, text) -> {
            syncing = true;
            try {
                int value = Integer.parseInt(text.strip());
                if (value >= 8 && value <= 64) lengthSlider.setValue(value);
            } catch (NumberFormatException ignored) {
                // A partially typed length is validated before generation.
            } finally { syncing = false; }
            optionsChanged();
        });
        for (var group : new CheckBox[]{upper, lower, digits, symbols, excludeSimilar}) {
            group.selectedProperty().addListener((_, _, _) -> optionsChanged());
        }
        generatorTitle.setGraphic(Glyph.KEY.icon());
        for (int length : new int[]{12, 16, 20, 24, 32}) {
            String value = Integer.toString(length);
            var button = new Button(value);
            button.setId("length" + length);
            button.setAccessibleText("Set length to " + value);
            button.setOnAction(_ -> generatorLength.setText(value));
            generatorLength.textProperty().subscribe(current ->
                    button.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("chosen"), value.equals(current)));
            quickLengths.getChildren().add(button);
        }
        if (dismiss == null) useGenerated.setText("Use in new login");
        closeGenerator.setVisible(dismiss != null);
        closeGenerator.setManaged(dismiss != null);
        generate.setDefaultButton(dismiss != null);
        symbols.setTooltip(new Tooltip(Group.SYMBOLS.alphabet()));
        generatorLength.setOnAction(event -> {
            if (!generate.isDisabled()) generate();
            event.consume();
        });
        updateEstimate();
        display();
    }

    private EnumSet<Group> groups() {
        var selected = EnumSet.noneOf(Group.class);
        if (upper.isSelected()) selected.add(Group.UPPER);
        if (lower.isSelected()) selected.add(Group.LOWER);
        if (digits.isSelected()) selected.add(Group.DIGITS);
        if (symbols.isSelected()) selected.add(Group.SYMBOLS);
        return selected;
    }

    private void updateEstimate() {
        try {
            int size = Integer.parseInt(generatorLength.getText().strip());
            double bits = PasswordGenerator.entropyBits(size, groups(), excludeSimilar.isSelected());
            entropy.setText("≈ " + Math.round(bits) + " bits");
        } catch (IllegalArgumentException invalid) {
            entropy.setText("— bits");
        }
    }

    void focus() { generatorLength.requestFocus(); }

    private void optionsChanged() {
        updateEstimate();
        if (password == null && cancelGeneration == null) {
            if (generatorStatus.getStyleClass().contains("error")) message("", false);
            return;
        }
        if (cancelGeneration != null) cancelGeneration.run();
        cancelGeneration = null;
        generate.setDisable(false);
        password = null;
        conceal();
        message("Settings changed. Generate a new password.", false);
    }

    @FXML private void generate() {
        timer.stop();
        password = null;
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
        var groups = groups();
        boolean exclude = excludeSimilar.isSelected();
        if (groups.isEmpty()) {
            message("Select at least one character group.", true);
            upper.requestFocus();
            return;
        }
        generate.setDisable(true);
        message("Generating…", false);
        cancelGeneration = tasks.run(() -> PasswordGenerator.generate(length, groups, exclude), value -> {
            cancelGeneration = null;
            password = value;
            timer.toggle(prefs.revealSeconds());
            generate.setDisable(false);
            display();
            message("Password generated. " + length + " characters.", false);
        }, error -> {
            cancelGeneration = null;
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
        generated.setText(available ? (timer.shown() ? password : "•".repeat(Math.min(24, password.length()))) : "No password yet");
        toggleGenerated.setDisable(!available);
        copyGenerated.setDisable(!available);
        useGenerated.setDisable(!available);
    }

    @FXML private void toggle() {
        timer.toggle(prefs.revealSeconds());
        display();
    }

    @FXML private void copy() {
        if (password == null) return;
        String feedback = clipboard.copy(password);
        message(feedback, !feedback.startsWith("Copied."));
    }

    @FXML private void use() {
        if (password != null && use != null) {
            use.accept(password);
            if (dismiss != null) dismiss.run();
        }
    }

    @FXML private void dismiss() { dismiss.run(); }

    @Override public void close() {
        tasks.close();
        cancelGeneration = null;
        if (timer != null) timer.stop();
        password = null;
        if (generated != null) display();
    }
}
