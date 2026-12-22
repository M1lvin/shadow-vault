package kg.ecla.shadowvault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Device-local display preferences. The file contains only SQLite category IDs. */
public final class SidebarPins {
    private static final int LIMIT = 4 * 1024 * 1024;
    private final Path file;
    private final Executor worker;
    private volatile Set<Integer> pins = Set.of();
    private volatile boolean unreadable;

    SidebarPins(Path file, Executor worker) {
        this.file = file;
        this.worker = worker;
    }

    void load() {
        pins = Set.of();
        unreadable = false;
        if (Files.notExists(file)) return;
        try (var input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(LIMIT + 1);
            if (bytes.length > LIMIT) throw new IOException("Sidebar preferences too large.");
            var text = java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes));
            var stored = new HashSet<Integer>();
            text.toString().lines().forEach(line -> {
                try {
                    int id = Integer.parseInt(line);
                    if (id > 0) stored.add(id);
                } catch (NumberFormatException ignored) {
                    // Skip an invalid preference without blocking access to the vault.
                }
            });
            pins = Set.copyOf(stored);
        } catch (IOException e) {
            unreadable = true;
            System.err.println("Could not read sidebar preferences.");
        }
    }

    public boolean unreadable() { return unreadable; }

    public boolean contains(Integer id) { return id != null && pins.contains(id); }

    public void set(int id, boolean pinned) {
        if (unreadable) return;
        var updated = new HashSet<>(pins);
        if (pinned ? updated.add(id) : updated.remove(id)) save(updated);
    }

    public void clear() {
        if (!pins.isEmpty()) save(Set.of());
    }

    private void save(Set<Integer> updated) {
        var snapshot = Set.copyOf(updated);
        pins = snapshot;
        worker.execute(() -> {
            try {
                var staged = Files.createTempFile(file.getParent(), ".shadow-vault-pins-", ".tmp");
                try {
                    Files.write(staged, snapshot.stream().sorted().map(String::valueOf).toList());
                    if (Files.size(staged) > LIMIT) throw new IOException("Sidebar preferences too large.");
                    Files.move(staged, file, ATOMIC_MOVE, REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(staged);
                }
            } catch (IOException e) {
                System.err.println("Could not save sidebar preferences.");
            }
        });
    }
}
