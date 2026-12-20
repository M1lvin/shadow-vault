package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;
import kg.ecla.shadowvault.model.DashboardLayout;
import kg.ecla.shadowvault.model.DashboardLayout.*;

/** Independent from guided setup and vault contents. Read and written on the vault worker. */
public final class DashboardStore {
    private final Path file;
    private volatile DashboardLayout current = DashboardLayout.DEFAULT;

    public DashboardStore(Path file) { this.file = file; }
    public DashboardLayout current() { return current; }

    public void load() {
        current = DashboardLayout.DEFAULT;
        if (Files.notExists(file)) return;
        try (var input = Files.newInputStream(file)) {
            var data = input.readNBytes(2049);
            if (data.length > 2048) throw new IOException();
            var p = new Properties();
            p.load(new java.io.ByteArrayInputStream(data));
            boolean below = switch (p.getProperty("position", "")) {
                case "top" -> false;
                case "bottom" -> true;
                default -> throw new IllegalArgumentException();
            };
            current = new DashboardLayout(read(p, Area.COUNTERS), read(p, Area.LEFT), read(p, Area.RIGHT), below);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Dashboard layout unavailable. Using defaults.");
        }
    }

    private static List<Block> read(Properties p, Area area) {
        String text = p.getProperty(area.name());
        if (text == null) throw new IllegalArgumentException();
        if (text.isEmpty()) return List.of();
        return Arrays.stream(text.split(",", -1)).map(Block::valueOf).toList();
    }

    public void save(DashboardLayout next) throws IOException {
        var p = new Properties();
        p.setProperty("position", next.below() ? "bottom" : "top");
        for (Area area : Area.values()) {
            p.setProperty(area.name(), next.in(area).stream().map(Block::name).collect(Collectors.joining(",")));
        }
        Path temp = Files.createTempFile(file.getParent(), "layout-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temp)) {
                p.store(output, "Shadow Vault dashboard v1");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            current = next;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
