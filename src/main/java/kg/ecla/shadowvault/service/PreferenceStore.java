package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.Properties;
import java.util.stream.Collectors;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.*;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;

/** Called on the vault worker. Publish a new immutable snapshot only after a successful replace. */
public final class PreferenceStore {
    private final Path file;
    private volatile Preferences current = Preferences.DEFAULT;
    private volatile boolean configured;

    public PreferenceStore(Path file) { this.file = file; }

    public Preferences current() { return current; }
    public boolean configured() { return configured; }

    public void load() {
        current = Preferences.DEFAULT;
        configured = false;
        if (Files.notExists(file)) return;
        try (var input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(8193);
            if (bytes.length > 8192) throw new IOException();
            var p = new Properties();
            p.load(new java.io.ByteArrayInputStream(bytes));
            var groups = EnumSet.noneOf(Group.class);
            for (String name : p.getProperty("groups", "").split(",")) groups.add(Group.valueOf(name));
            p.putIfAbsent("liveScenery", "true");
            p.putIfAbsent("showColumns", "false");
            if (!p.containsKey("textSize")) p.setProperty("textSize", flag(p, "largeText") ? "16" : "14");
            current = new Preferences(Theme.valueOf(p.getProperty("theme", "")),
                    Accent.valueOf(p.getProperty("accent", "")), Motion.valueOf(p.getProperty("motion", "")),
                    flag(p, "rounded"), flag(p, "landscape"), flag(p, "liveScenery"), Density.valueOf(p.getProperty("density", "")),
                    Integer.parseInt(p.getProperty("textSize")), flag(p, "showColumns"), Home.valueOf(p.getProperty("home", "")),
                    Sort.valueOf(p.getProperty("sort", "")), flag(p, "preview"), flag(p, "showWebsites"),
                    flag(p, "showCounts"), flag(p, "hideOwner"), Avatar.valueOf(p.getProperty("avatar", "")),
                    Integer.parseInt(p.getProperty("lockMinutes")), flag(p, "lockMinimized"),
                    Integer.parseInt(p.getProperty("clipboardSeconds")), Integer.parseInt(p.getProperty("revealSeconds")),
                    Integer.parseInt(p.getProperty("length")), groups);
            configured = true;
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Preferences unavailable. Using defaults.");
        }
    }

    private static boolean flag(Properties p, String key) {
        return switch (p.getProperty(key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException();
        };
    }

    public void save(Preferences value) throws IOException {
        var p = new Properties();
        p.setProperty("theme", value.theme().name());
        p.setProperty("accent", value.accent().name());
        p.setProperty("motion", value.motion().name());
        p.setProperty("rounded", Boolean.toString(value.rounded()));
        p.setProperty("landscape", Boolean.toString(value.landscape()));
        p.setProperty("liveScenery", Boolean.toString(value.liveScenery()));
        p.setProperty("density", value.density().name());
        p.setProperty("largeText", Boolean.toString(value.largeText()));
        p.setProperty("textSize", Integer.toString(value.textSize()));
        p.setProperty("showColumns", Boolean.toString(value.showColumns()));
        p.setProperty("home", value.home().name());
        p.setProperty("sort", value.sort().name());
        p.setProperty("preview", Boolean.toString(value.preview()));
        p.setProperty("showWebsites", Boolean.toString(value.showWebsites()));
        p.setProperty("showCounts", Boolean.toString(value.showCounts()));
        p.setProperty("hideOwner", Boolean.toString(value.hideOwner()));
        p.setProperty("avatar", value.avatar().name());
        p.setProperty("lockMinutes", Integer.toString(value.lockMinutes()));
        p.setProperty("lockMinimized", Boolean.toString(value.lockMinimized()));
        p.setProperty("clipboardSeconds", Integer.toString(value.clipboardSeconds()));
        p.setProperty("revealSeconds", Integer.toString(value.revealSeconds()));
        p.setProperty("length", Integer.toString(value.length()));
        p.setProperty("groups", value.groups().stream().map(Group::name).sorted().collect(Collectors.joining(",")));
        Path temp = Files.createTempFile(file.getParent(), "prefs-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temp)) {
                p.store(output, "Shadow Vault device preferences v1");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            current = value;
            configured = true;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
