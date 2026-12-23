package kg.ecla.shadowvault.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;
import kg.ecla.shadowvault.App;
import kg.ecla.shadowvault.model.Preferences.Accent;
import kg.ecla.shadowvault.model.Preferences.Theme;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppearanceContrastTest {
    @Test void textRemainsLegibleAcrossThemesAndAccentChoices() throws IOException {
        String css;
        try (var resource = App.class.getResourceAsStream("css/vault.css")) {
            assertNotNull(resource);
            css = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (var theme : Theme.values()) {
            var palette = palette(css, theme);
            var surfaces = List.of("bg", "side", "raised", "panel", "selected", "hover");
            for (String text : List.of("text", "muted", "success", "danger", "warning")) {
                for (String bg : surfaces) check(theme, palette.get(text), palette.get(bg));
            }
            check(theme, palette.get("danger"), palette.get("danger-bg"));
            if (theme == Theme.GLASS) {
                for (String tile : List.of("action-blue", "folder-gold", "folder-purple", "folder-teal"))
                    check(theme, palette.get("action-ink"), palette.get(tile));
            }
            for (var choice : Accent.values()) {
                var accent = Color.web(Appearance.accent(theme, choice));
                for (String bg : surfaces) check(theme, accent, palette.get(bg));
                check(theme, palette.get("ink"), accent);
            }
        }
    }

    // Apply the base and matching theme declarations in stylesheet order.
    private static Map<String, Color> palette(String css, Theme theme) {
        var values = new HashMap<String, Color>();
        var rules = Pattern.compile("([^{}]+)\\{([^{}]+)}").matcher(css.replaceAll("(?s)/\\*.*?\\*/", ""));
        var color = Pattern.compile("-sv-([a-z-]+):\\s*(#[a-fA-F0-9]{6}|white);");
        while (rules.find()) {
            var names = List.of(rules.group(1).strip().split("\\s*,\\s*"));
            if (!names.contains(".root") && !names.contains(".root." + theme.name().toLowerCase(Locale.ROOT))) continue;
            var entries = color.matcher(rules.group(2));
            while (entries.find()) values.put(entries.group(1), Color.web(entries.group(2)));
        }
        return values;
    }

    private static void check(Theme theme, Color foreground, Color background) {
        double a = luminance(foreground), b = luminance(background);
        double ratio = (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
        assertTrue(ratio >= 4.5, () -> theme + " " + foreground + " on " + background + " = " + ratio);
    }

    private static double luminance(Color color) {
        return .2126 * linear(color.getRed()) + .7152 * linear(color.getGreen()) + .0722 * linear(color.getBlue());
    }

    private static double linear(double component) {
        return component <= .04045 ? component / 12.92 : Math.pow((component + .055) / 1.055, 2.4);
    }
}
