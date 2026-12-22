package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Only geometry is stored here. Reads and writes run on the vault worker. */
public final class WorkspaceStore {
    public record Layout(int sidebar, int details, boolean collapsed) {
        public static final Layout DEFAULT = new Layout(224, 430, false);

        public Layout {
            sidebar = Math.clamp(sidebar, 206, 320);
            details = Math.clamp(details, 320, 680);
        }
    }

    private final Path file;
    private volatile Layout current = Layout.DEFAULT;

    public WorkspaceStore(Path file) { this.file = file; }
    public Layout current() { return current; }

    public void load() {
        current = Layout.DEFAULT;
        if (Files.notExists(file)) return;
        try (var stream = Files.newInputStream(file)) {
            String text = new String(stream.readNBytes(41), java.nio.charset.StandardCharsets.US_ASCII);
            if (!text.matches("[0-9]{3},[0-9]{3},(true|false)")) return;
            var parts = text.split(",");
            current = new Layout(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Boolean.parseBoolean(parts[2]));
        } catch (IOException ignored) {
            // A missing preference must not prevent sign-in.
        }
    }

    public void save(Layout layout) throws IOException {
        var temp = Files.createTempFile(file.getParent(), ".shadow-vault-workspace-", ".tmp");
        try {
            Files.writeString(temp, layout.sidebar() + "," + layout.details() + "," + layout.collapsed());
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            current = layout;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
