package kg.ecla.shadowvault.controller;

import java.util.Locale;
import javafx.animation.*;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.util.Duration;
import javafx.util.StringConverter;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.*;

final class Appearance {
    private Appearance() {}

    private static boolean fontsReady;

    static void loadFonts() {
        if (fontsReady) return;
        for (String weight : new String[]{"Regular", "SemiBold", "Bold"}) {
            var font = kg.ecla.shadowvault.App.class.getResource("fonts/Inter-" + weight + ".ttf");
            if (font != null) javafx.scene.text.Font.loadFont(font.toExternalForm(), 14);
        }
        fontsReady = true;
    }

    static String accent(Theme theme, Accent choice) {
        boolean light = theme.light();
        return switch (choice) {
            case AUTO -> switch (theme) {
                case GLASS -> "#82BCFF";
                case OBSIDIAN, GRAPHITE, EMERALD, PEARL, AURORA -> accent(theme, Accent.MINT);
                case MIDNIGHT, GLACIER -> accent(theme, Accent.BLUE);
                case DUSK -> accent(theme, Accent.LILAC);
                case SOLSTICE -> accent(theme, Accent.AMBER);
            };
            case MINT -> light ? "#007364" : "#68E2C2";
            case BLUE -> light ? "#235AC6" : "#88B9FF";
            case LILAC -> light ? "#7041BB" : "#C2A5FF";
            case ROSE -> light ? "#B12860" : "#FF9CBF";
            case AMBER -> light ? "#AE4719" : "#FFBE72";
        };
    }

    static void apply(Node root, Preferences p) {
        for (Theme theme : Theme.values()) root.getStyleClass().remove(theme.name().toLowerCase(Locale.ROOT));
        root.getStyleClass().removeAll("square", "large", "animated", "glide", "system-accent");
        root.getStyleClass().add(p.theme().name().toLowerCase(Locale.ROOT));
        if (p.theme() == Theme.GLASS && p.accent() == Accent.AUTO) root.getStyleClass().add("system-accent");
        if (!p.rounded()) root.getStyleClass().add("square");
        if (p.largeText()) root.getStyleClass().add("large");
        if (p.motion() != Motion.OFF) root.getStyleClass().add("animated");
        if (p.motion() == Motion.GLIDE) root.getStyleClass().add("glide");
        root.setStyle("-sv-accent: " + accent(p.theme(), p.accent()) + "; -fx-font-size: " + p.textSize() + "px;");
    }

    static Animation enter(Node node, Motion motion, int dx, int dy) {
        if (node.getProperties().remove("entrance") instanceof Animation running) running.stop();
        node.setTranslateX(0);
        node.setTranslateY(0);
        node.setOpacity(1);
        if (motion == Motion.OFF) return null;
        var duration = Duration.millis(motion == Motion.GLIDE ? 215 : 125);
        var fade = new FadeTransition(duration, node);
        fade.setFromValue(0.42);
        fade.setToValue(1);
        var animation = new ParallelTransition(fade);
        if (motion == Motion.GLIDE) {
            var slide = new TranslateTransition(duration, node);
            slide.setFromX(dx);
            slide.setFromY(dy);
            slide.setToX(0);
            slide.setToY(0);
            slide.setInterpolator(Interpolator.EASE_OUT);
            animation.getChildren().add(slide);
        }
        node.getProperties().put("entrance", animation);
        animation.setOnFinished(_ -> node.getProperties().remove("entrance", animation));
        animation.play();
        return animation;
    }

    static int rowHeight(Preferences p) {
        return switch (p.density()) {
            case COMPACT -> p.largeText() ? 51 : 46;
            case REGULAR -> 62;
            case ROOMY -> 76;
        };
    }

    static String label(Object value) {
        return switch (value) {
            case Sort.TITLE -> "Title A–Z";
            case Sort.REVERSE_TITLE -> "Title Z–A";
            case Sort.UPDATED -> "Last updated";
            case Sort.CREATED -> "Newest first";
            case Home.SECURE_NOTES -> "Secure notes";
            case Home.ALL_ITEMS -> "All items";
            case Accent.AUTO -> "Theme color";
            case Theme.GLASS -> "Black Glass";
            case Enum<?> item -> item.name().substring(0, 1) + item.name().substring(1).toLowerCase(Locale.ROOT);
            default -> value.toString();
        };
    }

    static <T> void options(ComboBox<T> box, T[] values, String suffix) {
        box.getItems().setAll(java.util.List.of(values));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T v) { return v == null ? "" : label(v) + suffix; }
            @Override public T fromString(String text) { throw new UnsupportedOperationException(); }
        });
    }
}
