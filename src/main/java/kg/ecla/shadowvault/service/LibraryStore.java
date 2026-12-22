package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.CategoryStyle;
import kg.ecla.shadowvault.model.Item;

/** Device-local metadata. Only the vault worker writes. Readers see immutable snapshots. */
public final class LibraryStore {
    private static final int LIMIT = 4 * 1024 * 1024;
    private static final int RECENT = 32;
    private final Path file;
    private volatile State current = State.EMPTY;
    private volatile boolean unavailable;
    // Keep unreadable preferences intact. A later successful load can re-enable writes.
    private boolean unreadable;

    public record State(Set<UUID> stars, Map<Integer, CategoryStyle> styles, List<Integer> order,
                        List<UUID> recent, LocalDate backup) {
        private static final State EMPTY = new State(Set.of(), Map.of(), List.of(), List.of(), null);

        public State {
            stars = Set.copyOf(stars);
            styles = Map.copyOf(styles);
            order = List.copyOf(order);
            recent = List.copyOf(recent);
        }

        public CategoryStyle style(Category category) {
            return category.id() == null ? CategoryStyle.DEFAULT
                    : styles.getOrDefault(category.id(), CategoryStyle.DEFAULT);
        }

        public Comparator<Item> byUpdate() {
            return Comparator.comparing(Item::updated).reversed().thenComparingInt(item -> {
                int i = recent.indexOf(item.id());
                return i < 0 ? RECENT : i;
            });
        }
    }

    public LibraryStore(Path file) { this.file = file; }
    public State current() { return current; }
    public boolean unavailable() { return unavailable; }

    public void load() {
        current = State.EMPTY;
        unavailable = false;
        unreadable = false;
        if (Files.notExists(file)) return;
        try (var input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(LIMIT + 1);
            if (bytes.length > LIMIT) throw new IOException();
            var p = new Properties();
            p.load(new java.io.ByteArrayInputStream(bytes));
            var styles = new HashMap<Integer, CategoryStyle>();
            for (String key : p.stringPropertyNames()) {
                if (!key.startsWith("style.")) continue;
                String[] fields = p.getProperty(key).split(",", -1);
                if (fields.length != 2) throw new IOException();
                styles.put(Integer.valueOf(key.substring(6)), new CategoryStyle(Integer.parseInt(fields[0]),
                        CategoryStyle.Symbol.valueOf(fields[1])));
            }
            var stars = Arrays.stream(parts(p, "stars")).map(UUID::fromString).collect(Collectors.toSet());
            var order = Arrays.stream(parts(p, "order")).map(Integer::valueOf).distinct().toList();
            var recent = Arrays.stream(parts(p, "recent")).map(UUID::fromString).distinct().limit(RECENT).toList();
            current = new State(stars, styles, order, recent,
                    p.containsKey("backup") ? LocalDate.parse(p.getProperty("backup")) : null);
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException e) {
            unreadable = true;
            unavailable = true;
        }
    }

    private static String[] parts(Properties p, String name) {
        String text = p.getProperty(name, "");
        return text.isEmpty() ? new String[0] : text.split(",");
    }

    public void favorite(UUID id, boolean selected) throws IOException {
        var s = current;
        var updated = new HashSet<>(s.stars);
        if (selected ? updated.add(id) : updated.remove(id))
            save(new State(updated, s.styles, s.order, s.recent, s.backup));
    }

    public void reorder(List<Integer> ids) throws IOException {
        var s = current;
        save(new State(s.stars, s.styles, ids, s.recent, s.backup));
    }

    // Metadata failures must never report a committed vault edit as failed.
    public void category(int id, CategoryStyle style) {
        var s = current;
        var styles = new HashMap<>(s.styles);
        var order = new ArrayList<>(s.order);
        if (style == null) order.remove(Integer.valueOf(id));
        if (style == null || style.equals(CategoryStyle.DEFAULT)) styles.remove(id);
        else styles.put(id, style);
        afterCommit(new State(s.stars, styles, order, s.recent, s.backup));
    }

    public void changed(UUID id, boolean deleted) {
        var s = current;
        var recent = new ArrayList<>(s.recent);
        recent.remove(id);
        var stars = new HashSet<>(s.stars);
        if (deleted) stars.remove(id);
        else recent.addFirst(id);
        if (recent.size() > RECENT) recent.removeLast();
        afterCommit(new State(stars, s.styles, s.order, recent, s.backup));
    }

    public void backedUp(LocalDate date) {
        var s = current;
        afterCommit(new State(s.stars, s.styles, s.order, s.recent, date));
    }

    public void restored() {
        // Category IDs can be reused by a different vault. Never apply old styles after replacement.
        afterCommit(State.EMPTY);
    }

    private void afterCommit(State next) {
        if (next.equals(current)) return;
        try {
            save(next);
        } catch (IOException e) {
            current = next;
            unavailable = true;
        }
    }

    private static String join(Collection<?> values) {
        return values.stream().map(Object::toString).collect(Collectors.joining(","));
    }

    private void save(State next) throws IOException {
        if (unreadable) throw new IOException("Library preferences could not be loaded.");
        var p = new Properties();
        p.setProperty("stars", join(next.stars));
        p.setProperty("order", join(next.order));
        p.setProperty("recent", join(next.recent));
        next.styles.forEach((id, value) -> p.setProperty("style." + id, value.tone() + "," + value.symbol()));
        if (next.backup != null) p.setProperty("backup", next.backup.toString());
        Path stage = Files.createTempFile(file.getParent(), ".shadow-vault-layout-", ".tmp");
        try {
            try (var out = Files.newOutputStream(stage)) {
                p.store(out, "Shadow Vault library preferences v1");
            }
            if (Files.size(stage) > LIMIT) throw new IOException("Library preferences too large.");
            Files.move(stage, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            current = next;
            unavailable = false;
        } finally {
            Files.deleteIfExists(stage);
        }
    }
}
