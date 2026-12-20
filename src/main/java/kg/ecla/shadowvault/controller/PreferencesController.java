package kg.ecla.shadowvault.controller;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.animation.Animation;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.*;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;
import kg.ecla.shadowvault.service.PreferenceStore;

final class PreferencesController {
    @FXML private VBox preferencesCard, stylePage, workspacePage, privacyPage, generatorPage;
    @FXML private ScrollPane settingsScroll;
    @FXML private Label preferencesTitle, preferencesStep, preferencesStatus, presetLengthLabel, accentName;
    @FXML private HBox themeChoices, swatches, avatars;
    @FXML private ComboBox<Motion> motionStyle;
    @FXML private ComboBox<Density> density;
    @FXML private ComboBox<Home> startPage;
    @FXML private ComboBox<Sort> defaultSort;
    @FXML private ComboBox<Integer> idleTime, clipboardTime, revealTime;
    @FXML private CheckBox rounded, landscape, largeText, previewDetails, showWebsites, showCounts, hideOwner,
            minimizeLock, presetUpper, presetLower, presetDigits, presetSymbols;
    @FXML private Slider presetLength;
    @FXML private Button styleTab, workspaceTab, privacyTab, generatorTab, savePreferences, cancelPreferences,
            previousStep, previewMotion;
    private List<Button> tabs;
    private List<VBox> pages;
    private final PreferenceStore store;
    private final Tasks tasks;
    private final Consumer<Preferences> preview;
    private final Consumer<Boolean> finish;
    private final boolean firstRun;
    private Theme theme;
    private Accent accent;
    private Avatar avatar;
    private int index;
    private Animation animation;

    PreferencesController(PreferenceStore store, Tasks tasks, Consumer<Preferences> preview, Consumer<Boolean> finish) {
        this.store = store;
        this.tasks = tasks;
        this.preview = preview;
        this.finish = finish;
        firstRun = !store.configured();
    }

    @FXML private void initialize() {
        tabs = List.of(styleTab, workspaceTab, privacyTab, generatorTab);
        pages = List.of(stylePage, workspacePage, privacyPage, generatorPage);
        tabs.forEach(tab -> tab.setOnAction(e -> page(tabs.indexOf(tab))));
        preferencesTitle.setText(firstRun ? "Personalize your vault" : "Settings");
        cancelPreferences.setText(firstRun ? "Use defaults" : "Cancel");
        Appearance.options(motionStyle, Motion.values(), "");
        Appearance.options(density, Density.values(), "");
        Appearance.options(startPage, Home.values(), "");
        Appearance.options(defaultSort, Sort.values(), "");
        Appearance.options(idleTime, Preferences.LOCK_TIMES.toArray(Integer[]::new), " min");
        Appearance.options(clipboardTime, Preferences.COPY_TIMES.toArray(Integer[]::new), " sec");
        Appearance.options(revealTime, Preferences.REVEAL_TIMES.toArray(Integer[]::new), " sec");
        for (var value : Theme.values()) {
            var art = new Landscape(Landscape.Size.SWATCH, value, true);
            art.setPrefSize(143, 65);
            var tile = choice(themeChoices, value, () -> theme = value);
            tile.setContentDisplay(ContentDisplay.TOP);
            tile.setGraphic(art);
            tile.setText(Appearance.label(value));
            tile.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(tile, Priority.ALWAYS);
        }
        for (var value : Accent.values()) choice(swatches, value, () -> accent = value);
        for (var value : Avatar.values()) {
            var tile = choice(avatars, value, () -> avatar = value);
            tile.setText(avatarText(value, "A"));
        }
        presetLength.valueProperty().addListener((_, _, v) -> presetLengthLabel.setText(v.intValue() + ""));
        fill(store.current());
        page(0);
        boxes().values().forEach(box -> box.setOnAction(e -> {
            if (box.isSelected()) message("Changes apply on this device. You can revisit Settings at any time.", false);
        }));
        for (var box : List.of(rounded, largeText, landscape, hideOwner, showCounts, showWebsites)) {
            box.setOnAction(e -> update());
        }
        density.setOnAction(e -> update());
        motionStyle.setOnAction(e -> { update(); animate(); });
    }

    static String avatarText(Avatar value, String initial) {
        return switch (value) {
            case INITIAL -> initial;
            case MOUNTAIN -> "▲";
            case MOON -> "☾";
            case STAR -> "✦";
            case DIAMOND -> "◆";
        };
    }

    private Button choice(HBox row, Enum<?> value, Runnable pick) {
        var button = new Button();
        button.setUserData(value);
        button.setId("pick" + value.name());
        button.setAccessibleText(Appearance.label(value));
        button.setTooltip(new Tooltip(Appearance.label(value)));
        button.getStyleClass().add(value instanceof Theme ? "theme-tile" : "option-circle");
        button.setOnAction(event -> {
            pick.run();
            update();
            if (value instanceof Theme) animate();
        });
        row.getChildren().add(button);
        return button;
    }

    private void fill(Preferences p) {
        theme = p.theme();
        accent = p.accent();
        avatar = p.avatar();
        startPage.setValue(p.home());
        defaultSort.setValue(p.sort());
        idleTime.setValue(p.lockMinutes());
        clipboardTime.setValue(p.clipboardSeconds());
        revealTime.setValue(p.revealSeconds());
        rounded.setSelected(p.rounded());
        landscape.setSelected(p.landscape());
        largeText.setSelected(p.largeText());
        previewDetails.setSelected(p.preview());
        showWebsites.setSelected(p.showWebsites());
        showCounts.setSelected(p.showCounts());
        hideOwner.setSelected(p.hideOwner());
        minimizeLock.setSelected(p.lockMinimized());
        presetLength.setValue(p.length());
        presetLengthLabel.setText(Integer.toString(p.length()));
        boxes().forEach((group, box) -> box.setSelected(p.groups().contains(group)));
        motionStyle.setValue(p.motion());
        density.setValue(p.density());
        update();
    }

    private Map<Group, CheckBox> boxes() {
        return Map.of(Group.UPPER, presetUpper, Group.LOWER, presetLower, Group.DIGITS, presetDigits,
                Group.SYMBOLS, presetSymbols);
    }

    private Preferences draft(boolean saving) {
        var groups = EnumSet.noneOf(Group.class);
        boxes().forEach((group, box) -> { if (box.isSelected()) groups.add(group); });
        if (groups.isEmpty()) {
            if (saving) return null;
            groups.addAll(store.current().groups());
        }
        return new Preferences(theme, accent, motionStyle.getValue(), rounded.isSelected(), landscape.isSelected(),
                density.getValue(), largeText.isSelected(), startPage.getValue(), defaultSort.getValue(),
                previewDetails.isSelected(), showWebsites.isSelected(), showCounts.isSelected(), hideOwner.isSelected(),
                avatar, idleTime.getValue(), minimizeLock.isSelected(), clipboardTime.getValue(), revealTime.getValue(),
                (int) Math.round(presetLength.getValue()), groups);
    }

    private void update() {
        for (var row : List.of(themeChoices, swatches, avatars)) {
            for (var node : row.getChildren()) {
                var value = node.getUserData();
                boolean chosen = value == theme || value == accent || value == avatar;
                highlight(node, chosen);
                if (value instanceof Accent color) {
                    node.setStyle("-fx-background-color: " + Appearance.accent(theme, color) + ";");
                    ((Button) node).setText(color == Accent.AUTO ? "A" : chosen ? "✓" : "");
                }
            }
        }
        accentName.setText(Appearance.label(accent));
        previewMotion.setDisable(motionStyle.getValue() == Motion.OFF);
        preview.accept(draft(false));
    }

    private static void highlight(Node node, boolean chosen) {
        node.getStyleClass().remove("chosen");
        if (chosen) node.getStyleClass().add("chosen");
        node.setAccessibleHelp(chosen ? "Selected" : "");
    }

    private void page(int number) {
        index = number;
        for (int i = 0; i < tabs.size(); i++) {
            highlight(tabs.get(i), i == index);
            visible(pages.get(i), i == index);
        }
        settingsScroll.setVvalue(0);
        preferencesStep.setText(firstRun ? "Step " + (index + 1) + " of 4" : "This device");
        savePreferences.setText(firstRun ? index < 3 ? "Next" : "Finish setup" : "Save changes");
        visible(previousStep, firstRun && index > 0);
        message("Changes apply on this device. You can revisit Settings at any time.", false);
        animate();
    }

    private static void visible(Node node, boolean value) {
        node.setManaged(value);
        node.setVisible(value);
    }

    void focus() { tabs.get(index).requestFocus(); }

    @FXML private void animate() {
        if (animation != null) animation.stop();
        animation = Appearance.enter(pages.get(index), motionStyle.getValue(), 12, 0);
    }

    @FXML private void reset() {
        fill(Preferences.DEFAULT);
        page(0);
        message("Defaults selected. Save to keep them.", false);
    }

    @FXML private void previous() { page(index - 1); }

    @FXML private void next() {
        if (firstRun && index < 3) {
            page(index + 1);
            return;
        }
        Preferences value = draft(true);
        if (value == null) {
            page(3);
            message("Select at least one character group.", true);
            presetUpper.requestFocus();
            return;
        }
        persist(value);
    }

    @FXML private void cancel() {
        if (firstRun) persist(Preferences.DEFAULT);
        else finish.accept(false);
    }

    private void persist(Preferences value) {
        preferencesCard.setDisable(true);
        tasks.run(() -> {
            store.save(value);
            return value;
        }, saved -> finish.accept(true), error -> {
            preferencesCard.setDisable(false);
            message("Could not save settings. Check folder permissions and try again.", true);
            if (firstRun) {
                cancelPreferences.setText("Skip for now");
                cancelPreferences.setOnAction(e -> finish.accept(false));
            }
        });
    }

    private void message(String text, boolean error) {
        preferencesStatus.setText(text);
        preferencesStatus.getStyleClass().removeAll("error", "muted");
        preferencesStatus.getStyleClass().add(error ? "error" : "muted");
    }
}
