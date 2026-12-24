package kg.ecla.shadowvault.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kg.ecla.shadowvault.db.AccountMapDao;
import kg.ecla.shadowvault.model.AccountMap;
import kg.ecla.shadowvault.model.AccountMap.Account;
import kg.ecla.shadowvault.db.CategoryDao;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.db.EntryDao;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.CategorySummary;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.Listing;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.model.NoteData;
import kg.ecla.shadowvault.model.SecurityReport;
import kg.ecla.shadowvault.security.Session;

public final class VaultService {
    public static final int NOTE_LIMIT = 8192;
    private final Database db;
    private final EntryDao entries;
    private final AccountMapDao map = new AccountMapDao();
    private final CategoryDao categories;
    private final AuthService auth;
    private final Clock clock;

    public VaultService(Database db, EntryDao entries, AuthService auth, Clock clock) {
        this(db, entries, new CategoryDao(), auth, clock);
    }

    public VaultService(Database db, EntryDao entries, CategoryDao categories, AuthService auth, Clock clock) {
        this.db = db;
        this.entries = entries;
        this.categories = categories;
        this.auth = auth;
        this.clock = clock;
    }

    private void requireActive(Session session) {
        if (!auth.isCurrent(session)) throw new IllegalStateException("Vault is locked.");
    }

    private <T> T run(Session session, Database.Work<T> action) throws SQLException {
        requireActive(session);
        return db.transaction(c -> {
            requireActive(session);
            T result = action.run(c);
            requireActive(session);
            return result;
        });
    }

    public Listing list(Session session, String query, Category filter) throws SQLException {
        return list(session, query, filter, false);
    }

    public Listing list(Session session, String query, Category filter, boolean notesOnly) throws SQLException {
        return list(session, query, filter, notesOnly, null);
    }

    /** A non-null favorites set selects the Favorites view, including an empty set. */
    public Listing list(Session session, String query, Category filter, boolean notesOnly,
                        Set<UUID> favorites) throws SQLException {
        return run(session, c -> {
            check("search", query, 2048, false);
            var rows = entries.list(c, query.strip(), filter, notesOnly, favorites);
            return new Listing(rows.items(), categories.summaries(c), notesOnly, rows.favoriteCounts());
        });
    }

    public String loginLabel(Session session, UUID id) throws SQLException {
        return run(session, c -> entries.loginLabel(c, session.crypto(), id));
    }

    public EntryData read(Session session, UUID id) throws SQLException {
        return run(session, c -> entries.read(c, session.crypto(), id));
    }

    public SecurityReport audit(Session session) throws SQLException {
        return run(session, c -> audit(c, session));
    }

    private SecurityReport audit(java.sql.Connection c, Session session) throws SQLException {
        return audit(c, session, null);
    }

    private SecurityReport audit(java.sql.Connection c, Session session, List<Account> accounts) throws SQLException {
        var audit = new PasswordAudit();
        try {
            entries.visitLoginPasswords(c, session.crypto(), (id, title, category, password) -> {
                if (accounts != null) accounts.add(new Account(id, title, category));
                audit.accept(id, title, category, password);
            });
            return audit.report();
        } finally {
            audit.clear();
        }
    }

    public AccountMap accountMap(Session session) throws SQLException {
        return run(session, c -> {
            var accounts = new java.util.ArrayList<Account>();
            var report = audit(c, session, accounts);
            return new AccountMap(accounts, map.list(c, session.crypto()), report);
        });
    }

    public void addLink(Session session, AccountMap.Link link) throws SQLException {
        run(session, c -> {
            map.add(c, session.crypto(), link);
            return null;
        });
    }

    public void removeLink(Session session, AccountMap.Link link) throws SQLException {
        run(session, c -> {
            map.remove(c, session.crypto(), link);
            return null;
        });
    }

    public UUID create(Session session, EntryData data) throws SQLException {
        return run(session, c -> {
            UUID id = UUID.randomUUID();
            entries.insert(c, session.crypto(), id, validate(data), LocalDate.now(clock));
            return id;
        });
    }

    public void update(Session session, UUID id, EntryData data) throws SQLException {
        run(session, c -> {
            entries.update(c, session.crypto(), id, validate(data), LocalDate.now(clock));
            return null;
        });
    }

    public void delete(Session session, UUID id) throws SQLException {
        run(session, c -> {
            map.detach(c, session.crypto(), id);
            entries.delete(c, id);
            return null;
        });
    }

    public List<CategorySummary> categories(Session session) throws SQLException {
        return run(session, categories::summaries);
    }

    public Category saveCategory(Session session, Category existing, String name, String description)
            throws SQLException {
        return run(session, c -> {
            String normalized = categoryName(name);
            check("description", description, 500, false);
            if (existing != null) requireStored(existing);
            // Check Unicode names inside the same transaction as the write. SQLite UNIQUE
            // also protects the canonical spelling from exact duplicates.
            for (var row : categories.summaries(c)) {
                Category category = row.category();
                if (existing != null && existing.id().equals(category.id())) continue;
                if (normalized.equalsIgnoreCase(category.name())) {
                    throw new ValidationException("name", "A category with this name already exists.");
                }
            }
            return existing == null ? categories.insert(c, normalized, description.strip())
                    : categories.update(c, existing.id(), normalized, description.strip());
        });
    }

    private static String categoryName(String name) {
        if (name == null) throw new ValidationException("name", "Enter a category name.");
        String clean = Normalizer.normalize(name, Normalizer.Form.NFC).replaceAll("(?U)\\s+", " ").strip();
        if (clean.isEmpty() || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new ValidationException("name", "Enter a category name.");
        }
        if (clean.codePointCount(0, clean.length()) > 64) {
            throw new ValidationException("name", "Use up to 64 characters for the category name.");
        }
        if (clean.equalsIgnoreCase(Category.ALL.name()) || clean.equalsIgnoreCase(Category.NONE.name())) {
            throw new ValidationException("name", "This name is reserved. Choose another name.");
        }
        return clean;
    }

    private static void requireStored(Category category) {
        if (category == null || category.id() == null || category.id() <= 0) {
            throw new ValidationException("name", "Select a saved category.");
        }
    }

    public void deleteCategory(Session session, Category category) throws SQLException {
        run(session, c -> {
            requireStored(category);
            categories.delete(c, category.id());
            return null;
        });
    }

    public static EntryData validate(EntryData data) {
        check("title", data.title(), 120, true);
        check("note", data.note(), NOTE_LIMIT, data instanceof NoteData);
        if (data.category() == null || Category.ALL.equals(data.category())) {
            throw new ValidationException("category", "Choose a category or Uncategorized.");
        }
        if (data instanceof NoteData) {
            return new NoteData(data.title().strip(), data.category(), data.note());
        }
        check("login", data.login(), 320, true);
        check("password", data.password(), 1024, true);
        check("website", data.website(), 2048, false);
        String website = data.website().strip();
        if (!website.isEmpty() && websiteUri(website).isEmpty()) {
            throw new ValidationException("website", "Use an http:// or https:// address without credentials.");
        }
        return new LoginData(data.title().strip(), website, data.category(), data.login(),
                data.password(), data.note());
    }

    // Check again on open. Imported entries did not necessarily pass through the editor.
    public static Optional<URI> websiteUri(String address) {
        if (address == null || address.isBlank() || address.length() > 2048) return Optional.empty();
        try {
            URI uri = new URI(address);
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getPort() > 65535
                    || uri.getRawAuthority().endsWith(":")
                    || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return Optional.empty();
            }
            return Optional.of(uri);
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    private static void check(String field, String value, int max, boolean required) {
        if (value == null || (required && value.isBlank())) {
            throw new ValidationException(field, "Enter a " + field + ".");
        }
        if (value.length() > max || value.indexOf('\0') >= 0) {
            throw new ValidationException(field, "Use up to " + max + " characters without null bytes.");
        }
    }
}
