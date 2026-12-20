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
    private final Path file;
    private final Executor worker;
    private volatile Set<Integer> pins = Set.of();

    SidebarPins(Path file, Executor worker) {
        this.file = file;
        this.worker = worker;
    }

    void load() {
        var stored = new HashSet<Integer>();
        try {
            if (Files.isRegularFile(file)) {
                for (String line : Files.readAllLines(file)) {
                    try {
                        int id = Integer.parseInt(line);
                        if (id > 0) stored.add(id);
                    } catch (NumberFormatException ignored) {
                        // Skip an invalid preference without blocking access to the vault.
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Could not read sidebar preferences.");
        }
        pins = Set.copyOf(stored);
    }

    public boolean contains(Integer id) { return id != null && pins.contains(id); }

    public void set(int id, boolean pinned) {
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
