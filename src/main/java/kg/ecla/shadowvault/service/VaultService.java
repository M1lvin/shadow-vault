package kg.ecla.shadowvault.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.db.EntryDao;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Listing;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.security.Session;

public final class VaultService {
    private final Database db;
    private final EntryDao entries;
    private final AuthService auth;
    private final Clock clock;

    public VaultService(Database db, EntryDao entries, AuthService auth, Clock clock) {
        this.db = db;
        this.entries = entries;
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
        return run(session, c -> {
            check("search", query, 2048, false);
            return entries.list(c, query.strip(), filter);
        });
    }

    public LoginData read(Session session, UUID id) throws SQLException {
        return run(session, c -> entries.read(c, session.crypto(), id));
    }

    public UUID create(Session session, LoginData data) throws SQLException {
        return run(session, c -> {
            UUID id = UUID.randomUUID();
            entries.insert(c, session.crypto(), id, validate(data), LocalDate.now(clock));
            return id;
        });
    }

    public void update(Session session, UUID id, LoginData data) throws SQLException {
        run(session, c -> {
            entries.update(c, session.crypto(), id, validate(data), LocalDate.now(clock));
            return null;
        });
    }

    public void delete(Session session, UUID id) throws SQLException {
        run(session, c -> {
            entries.delete(c, id);
            return null;
        });
    }

    public static LoginData validate(LoginData data) {
        check("title", data.title(), 120, true);
        check("login", data.login(), 320, true);
        check("password", data.password(), 1024, true);
        check("website", data.website(), 2048, false);
        check("note", data.note(), 8192, false);
        if (data.category() == null || Category.ALL.equals(data.category())) {
            throw new ValidationException("category", "Choose a category or Uncategorized.");
        }
        String website = data.website().strip();
        if (!website.isEmpty()) {
            try {
                URI uri = new URI(website);
                if (uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() > 65535 ||
                        !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                    throw new URISyntaxException("", "Expected an HTTP or HTTPS host.");
                }
            } catch (URISyntaxException e) {
                throw new ValidationException("website", "Use an http:// or https:// address without credentials.");
            }
        }
        return new LoginData(data.title().strip(), website, data.category(), data.login(),
                data.password(), data.note());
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
