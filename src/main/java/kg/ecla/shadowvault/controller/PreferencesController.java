package kg.ecla.shadowvault.controller;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.animation.Animation;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.*;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;
import kg.ecla.shadowvault.service.PreferenceStore;

final class PreferencesController {
    @FXML private VBox preferencesCard, stylePage, workspacePage, privacyPage, generatorPage;
    @FXML private ScrollPane settingsScroll;
    @FXML private StackPane setupHeader;
    @FXML private HBox stepProgress, settingsHeading, settingsTabs;
    @FXML private Label stepTitle, preferencesStep, preferencesStatus, presetLengthLabel, accentName;
    @FXML private FlowPane themeChoices;
    @FXML private ComboBox<Integer> textSize;
    @FXML private HBox swatches, avatars, previewRow;
    @FXML private Label previewBadge, previewAddress, previewTag, setupSummary;
    @FXML private ComboBox<Motion> motionStyle;
    @FXML private ComboBox<Density> density;
    @FXML private ComboBox<Home> startPage;
    @FXML private ComboBox<Sort> defaultSort;
    @FXML private ComboBox<Integer> idleTime, clipboardTime, revealTime;
    @FXML private CheckBox rounded, landscape, liveScenery, showColumns, previewDetails, showWebsites, showCounts, hideOwner,
            minimizeLock, presetUpper, presetLower, presetDigits, presetSymbols;
    @FXML private Slider presetLength;
    @FXML private Button resetPreferences, styleTab, workspaceTab, privacyTab, generatorTab, savePreferences, cancelPreferences,
            previousStep, previewMotion;
    private List<Button> tabs;
    private List<VBox> pages;
    private final PreferenceStore store;
    private final Tasks tasks;
    private final Consumer<Preferences> preview;
    private final Consumer<Boolean> finish;
    private final Consumer<PreferencesController> openGuide;
    private final boolean firstRun;
    private boolean guided, choosingTheme;
    @FXML private Button customizeDashboard, guidedSetup, manageUnlock;
    @FXML private Label preferencesTitle;
    private Theme originalTheme;
    private Landscape banner;
    private Theme theme;
    private Accent accent;
    private Avatar avatar;
    private int index;
    private Animation animation;

    PreferencesController(PreferenceStore store, Tasks tasks, Consumer<Preferences> preview,
                          Consumer<PreferencesController> openGuide, Consumer<Boolean> finish) {
        this.openGuide = openGuide;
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
        Appearance.options(motionStyle, Motion.values(), "");
        Appearance.options(density, Density.values(), "");
        Appearance.options(textSize, new Integer[]{13, 14, 15, 16, 17}, " px");
        Appearance.options(startPage, Home.values(), "");
        Appearance.options(defaultSort, Sort.values(), "");
        Appearance.options(idleTime, Preferences.LOCK_TIMES.toArray(Integer[]::new), " min");
        Appearance.options(clipboardTime, Preferences.COPY_TIMES.toArray(Integer[]::new), " sec");
        Appearance.options(revealTime, Preferences.REVEAL_TIMES.toArray(Integer[]::new), " sec");
        for (var value : Theme.values()) {
            var art = new Landscape(Landscape.Size.SWATCH, value, true);
            art.setPrefSize(106, 38);
            var tile = choice(themeChoices, value, () -> theme = value);
            tile.setContentDisplay(ContentDisplay.TOP);
            var selected = new StackPane(Glyph.CHECK.icon());
            selected.getStyleClass().add("tile-check");
            StackPane.setAlignment(selected, Pos.TOP_RIGHT);
            StackPane.setMargin(selected, new Insets(5));
            tile.setGraphic(new StackPane(art, selected));
            tile.setText(Appearance.label(value));
            tile.setMaxWidth(Double.MAX_VALUE);
            tile.setPrefWidth(124);
        }
        for (var value : Accent.values()) choice(swatches, value, () -> accent = value);
        for (var value : Avatar.values()) {
            var tile = choice(avatars, value, () -> avatar = value);
            tile.setText(avatarText(value, "A"));
        }
        presetLength.valueProperty().addListener((_, _, v) -> presetLengthLabel.setText(v.intValue() + ""));
        ItemCells.itemBadge(previewBadge, "Design archive", false);
        ItemCells.tag(previewTag, new Category(2, "Work"), kg.ecla.shadowvault.model.CategoryStyle.DEFAULT);
        for (var box : List.of(rounded, showColumns, landscape, liveScenery, previewDetails, showWebsites, showCounts,
                minimizeLock, hideOwner)) box.getStyleClass().add("switch");
        fill(store.current());
        if (firstRun) startPage.setValue(Home.DASHBOARD);
        page(0);
        boxes().values().forEach(box -> box.setOnAction(e -> {
            if (box.isSelected()) hint();
        }));
        for (var box : List.of(rounded, showColumns, landscape, liveScenery, hideOwner, showCounts, showWebsites)) {
            box.setOnAction(e -> update());
        }
        textSize.setOnAction(_ -> update());
        density.setOnAction(e -> update());
        motionStyle.setOnAction(e -> { update(); animate(); });
    }

    void chooseTheme() {
        choosingTheme = true;
        originalTheme = theme;
        visible(settingsTabs, false);
        settingsTabs.setDisable(true);
        for (Node control : List.of(resetPreferences, customizeDashboard, guidedSetup)) visible(control, false);
        for (Node child : stylePage.getChildren()) visible(child, child == themeChoices);
        preferencesTitle.setText("Choose your theme");
        themeChoices.setAlignment(javafx.geometry.Pos.CENTER);
        savePreferences.setText("Continue");
        cancelPreferences.setText("Skip");
        preferencesCard.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        message("Change your theme and other preferences anytime in Settings.", false);
        update();
        openGuide.accept(this);
    }

    void dashboardAction(Runnable open) {
        customizeDashboard.setGraphic(Glyph.SLIDERS.icon());
        customizeDashboard.setOnAction(_ -> open.run());
    }

    void unlockAction(Runnable open) {
        manageUnlock.setGraphic(Glyph.KEY.icon());
        manageUnlock.setOnAction(_ -> open.run());
        visible(manageUnlock, true);
    }

    boolean themeOnly() { return choosingTheme; }

    @FXML void guide() {
        if (guided || preferencesCard.isDisabled()) return;
        guided = true;
        visible(manageUnlock, false);
        visible(settingsHeading, false);
        visible(settingsTabs, false);
        settingsTabs.setDisable(true);
        visible(resetPreferences, false);
        visible(setupHeader, true);
        visible(stepProgress, true);
        if (firstRun) cancelPreferences.setText("Set up later");
        banner = new Landscape(Landscape.Size.BANNER, theme, rounded.isSelected());
        setupHeader.getChildren().addFirst(banner);
        for (var tab : tabs) {
            if (!stepProgress.getChildren().isEmpty()) {
                var bar = new Region();
                bar.getStyleClass().add("step-bar");
                HBox.setHgrow(bar, Priority.ALWAYS);
                stepProgress.getChildren().add(bar);
            }
            var step = new Label(tab.getText());
            step.getStyleClass().add("step-label");
            stepProgress.getChildren().add(step);
        }
        previousStep.setGraphic(Glyph.BACK.icon());
        savePreferences.setContentDisplay(ContentDisplay.RIGHT);
        visible(setupSummary, true);
        setupSummary.setGraphic(Glyph.SHIELD.icon());
        preferencesCard.getStyleClass().add("setup-card");
        preferencesCard.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        page(0);
        update();
        openGuide.accept(this);
    }

    VBox card() { return preferencesCard; }

    void requestClose() {
        if (!preferencesCard.isDisabled()) cancelPreferences.fire();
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

    private Button choice(Pane row, Enum<?> value, Runnable pick) {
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
        liveScenery.setSelected(p.liveScenery());
        textSize.setValue(p.textSize());
        showColumns.setSelected(p.showColumns());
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
        return new Preferences(theme, accent, motionStyle.getValue(), rounded.isSelected(), landscape.isSelected(), liveScenery.isSelected(),
                density.getValue(), textSize.getValue(), showColumns.isSelected(), startPage.getValue(), defaultSort.getValue(),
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
        landscape.setText(theme == Theme.GLASS ? "Glass backdrop" : "Scenic header");
        liveScenery.setDisable(motionStyle.getValue() != Motion.GLIDE);
        var value = draft(false);
        previewRow.setPrefHeight(Appearance.rowHeight(value));
        previewAddress.setText(value.showWebsites() ? "https://archive.example" : "Login");
        if (choosingTheme) {
            Appearance.apply(preferencesCard, value);
        } else if (guided) {
            Appearance.apply(preferencesCard, value);
            banner.setTheme(value.theme(), value.rounded());
            banner.live(value);
        } else {
            preview.accept(value);
        }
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
        if (guided) {
            stepTitle.setText(tabs.get(index).getText());
            preferencesStep.setText("Step " + (index + 1) + " of " + pages.size());
            for (int i = 0; i < pages.size(); i++) {
                var step = (Label) stepProgress.getChildren().get(i * 2);
                var numberLabel = new Label();
                numberLabel.getStyleClass().add("step-number");
                if (i < index) numberLabel.setGraphic(Glyph.CHECK.icon());
                else numberLabel.setText(Integer.toString(i + 1));
                step.setGraphic(numberLabel);
                highlight(step, i == index);
                highlight(numberLabel, i <= index);
                if (i > 0) highlight(stepProgress.getChildren().get(i * 2 - 1), i <= index);
            }
            boolean finish = index == pages.size() - 1;
            savePreferences.setGraphic((finish ? Glyph.CHECK : Glyph.NEXT).icon());
            if (finish) setupSummary.setText(Appearance.label(theme) + "   ·   " + Appearance.label(startPage.getValue())
                    + "   ·   Lock after " + idleTime.getValue() + " min   ·   Hide after " + revealTime.getValue() + " sec");
        }
        boolean last = index == pages.size() - 1;
        savePreferences.setText(guided ? (last ? "Finish setup" : "Next") : "Save changes");
        visible(previousStep, guided && index > 0);
        hint();
        animate();
    }

    private void hint() {
        if (!guided) message("Changes apply on this device.", false);
        else if (index == pages.size() - 1) message("Finish setup to save all four steps on this device.", false);
        else message("Up next  ·  " + tabs.get(index + 1).getText(), false);
    }

    private static void visible(Node node, boolean value) {
        node.setManaged(value);
        node.setVisible(value);
    }

    void focus() {
        if (guided || choosingTheme) savePreferences.requestFocus();
        else tabs.get(index).requestFocus();
    }

    @FXML private void animate() {
        if (animation != null) animation.stop();
        animation = Appearance.enter(pages.get(index), motionStyle.getValue(), 12, 0);
    }

    @FXML private void reset() {
        fill(Preferences.DEFAULT);
        page(0);
        message("Defaults selected. Save to keep them.", false);
    }

    @FXML private void previous() {
        if (guided && index > 0) {
            page(index - 1);
            if (index == 0) focus();
        }
    }

    @FXML private void next() {
        if (guided && index < pages.size() - 1) {
            page(index + 1);
            return;
        }
        Preferences value = draft(true);
        if (value == null) {
            page(pages.size() - 1);
            message("Select at least one character group.", true);
            presetUpper.requestFocus();
            return;
        }
        persist(value);
    }

    @FXML private void cancel() {
        if (choosingTheme) {
            theme = originalTheme;
            persist(draft(true));
            return;
        }
        finish.accept(false);
    }

    private void persist(Preferences value) {
        preferencesCard.setDisable(true);
        tasks.run(() -> {
            store.save(value);
            return value;
        }, saved -> finish.accept(true), error -> {
            preferencesCard.setDisable(false);
            message("Could not save settings. Check folder permissions and try again.", true);
        });
    }

    private void message(String text, boolean error) {
        preferencesStatus.setText(text);
        preferencesStatus.getStyleClass().removeAll("error", "muted");
        preferencesStatus.getStyleClass().add(error ? "error" : "muted");
    }
}
