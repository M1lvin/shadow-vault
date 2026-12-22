package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.EntryData;
import kg.ecla.shadowvault.model.EntryType;
import kg.ecla.shadowvault.model.Item;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.model.NoteData;
import kg.ecla.shadowvault.security.Crypto;

import static kg.ecla.shadowvault.security.Crypto.Field.*;

public final class EntryDao {
    @FunctionalInterface
    public interface PasswordVisitor {
        void accept(UUID id, String title, Category category, String password);
    }

    public void visitLoginPasswords(Connection c, Crypto crypto, PasswordVisitor visitor) throws SQLException {
        try (var ps = c.prepareStatement("""
                SELECT e.id, e.title, e.category_id, c.name, e.encrypted_password, e.crypto_version
                FROM vault_entries e LEFT JOIN categories c ON e.category_id = c.id
                WHERE e.entry_type = 'LOGIN'
                ORDER BY e.title COLLATE NOCASE, e.id
                """); var rs = ps.executeQuery()) {
            while (rs.next()) {
                if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
                UUID id = UUID.fromString(rs.getString("id"));
                String password = crypto.decrypt(id, PASSWORD, rs.getString("encrypted_password"),
                        Math.toIntExact(rs.getLong("crypto_version")));
                visitor.accept(id, rs.getString("title"), category(rs), password);
            }
        }
    }

    // SQLite's built-in lower() only folds ASCII. Compare public metadata on the vault worker.
    private static String searchKey(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toUpperCase(Locale.ROOT);
    }

    public record Rows(List<Item> items, Map<Category, Integer> favoriteCounts) {}

    public Rows list(Connection c, String query, Category filter, boolean notesOnly, Set<UUID> favorites)
            throws SQLException {
        if (favorites != null && favorites.isEmpty()) return new Rows(List.of(), Map.of());
        List<Item> rows = new ArrayList<>();
        Map<Category, Integer> counts = new HashMap<>();
        String needle = searchKey(query);
        try (var ps = c.prepareStatement("""
                SELECT e.id, e.entry_type, e.title, coalesce(e.website, '') AS website,
                       e.created_at, e.updated_at, e.category_id, c.name
                FROM vault_entries e LEFT JOIN categories c ON e.category_id = c.id
                WHERE (? OR e.entry_type = 'NOTE') AND (? OR e.category_id IS ?)
                ORDER BY e.title COLLATE NOCASE, e.id
                """)) {
            ps.setBoolean(1, !notesOnly);
            // In Favorites, count all starred rows before applying the active category and text filters.
            ps.setBoolean(2, favorites != null || Category.ALL.equals(filter));
            categoryId(ps, 3, filter);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
                    UUID id = UUID.fromString(rs.getString("id"));
                    if (favorites != null && !favorites.contains(id)) continue;
                    Category category = category(rs);
                    if (favorites != null) {
                        counts.merge(category, 1, Integer::sum);
                        if (!Category.ALL.equals(filter) && !Objects.equals(category.id(), filter.id())) continue;
                    }
                    EntryType type = EntryType.valueOf(rs.getString("entry_type"));
                    String title = rs.getString("title");
                    String website = rs.getString("website");
                    if (!needle.isEmpty() && !searchKey(title).contains(needle)
                            && (type != EntryType.LOGIN || !searchKey(website).contains(needle))) continue;
                    rows.add(new Item(id, type, title, website, category, LocalDate.parse(rs.getString("created_at")),
                            LocalDate.parse(rs.getString("updated_at"))));
                }
            }
        }
        return new Rows(List.copyOf(rows), Map.copyOf(counts));
    }

    private Category category(ResultSet rs) throws SQLException {
        long id = rs.getLong("category_id");
        return rs.wasNull() ? Category.NONE : new Category(CategoryDao.checkedId(id), rs.getString("name"));
    }

    private void categoryId(PreparedStatement ps, int index, Category category) throws SQLException {
        if (category.id() == null) ps.setNull(index, Types.INTEGER);
        else ps.setInt(index, category.id());
    }

    public String loginLabel(Connection c, Crypto crypto, UUID id) throws SQLException {
        try (var ps = c.prepareStatement("""
                SELECT encrypted_login, crypto_version FROM vault_entries
                WHERE id = ? AND entry_type = 'LOGIN'
                """)) {
            ps.setString(1, id.toString());
            try (var row = ps.executeQuery()) {
                if (!row.next()) throw new SQLException("Login not found.");
                return crypto.decrypt(id, LOGIN, row.getString(1), Math.toIntExact(row.getLong(2)));
            }
        }
    }

    public EntryData read(Connection c, Crypto crypto, UUID id) throws SQLException {
        try (var ps = c.prepareStatement("""
                SELECT e.entry_type, e.title, coalesce(e.website, '') AS website, e.category_id, c.name,
                       e.encrypted_login, e.encrypted_password, e.encrypted_note, e.crypto_version
                FROM vault_entries e LEFT JOIN categories c ON e.category_id = c.id
                WHERE e.id = ?
                """)) {
            ps.setString(1, id.toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Item not found.");
                int version = Math.toIntExact(rs.getLong("crypto_version"));
                String login = crypto.decrypt(id, LOGIN, rs.getString("encrypted_login"), version);
                String password = crypto.decrypt(id, PASSWORD, rs.getString("encrypted_password"), version);
                String note = crypto.decrypt(id, NOTE, rs.getString("encrypted_note"), version);
                String title = rs.getString("title");
                String website = rs.getString("website");
                if (EntryType.valueOf(rs.getString("entry_type")) == EntryType.NOTE) {
                    if (!login.isEmpty() || !password.isEmpty() || !website.isEmpty() || note.isBlank()) {
                        throw new SecurityException("Invalid secure note.");
                    }
                    return new NoteData(title, category(rs), note);
                }
                if (login.isBlank()) throw new SecurityException("Invalid login.");
                return new LoginData(title, website, category(rs), login, password, note);
            }
        }
    }

    public void insert(Connection c, Crypto crypto, UUID id, EntryData data, LocalDate date) throws SQLException {
        try (var ps = c.prepareStatement("""
                INSERT INTO vault_entries(category_id,title,website,encrypted_login,encrypted_password,
                    encrypted_note,crypto_version,updated_at,id,created_at,entry_type)
                VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            bind(ps, crypto, id, data, date);
            ps.setString(10, date.toString());
            ps.setString(11, data.type().name());
            Database.requireOne(ps.executeUpdate());
        }
    }

    public void update(Connection c, Crypto crypto, UUID id, EntryData data, LocalDate date) throws SQLException {
        EntryData existing = read(c, crypto, id);
        if (existing.type() != data.type()) throw new SQLException("Cannot change an item's type.");
        if (existing.login().equals(data.login()) && existing.password().equals(data.password())
                && existing.note().equals(data.note())) {
            try (var ps = c.prepareStatement("""
                    UPDATE vault_entries SET category_id=?, title=?, website=?, updated_at=? WHERE id=?
                    """)) {
                categoryId(ps, 1, data.category());
                ps.setString(2, data.title());
                ps.setString(3, data.website());
                ps.setString(4, date.toString());
                ps.setString(5, id.toString());
                Database.requireOne(ps.executeUpdate());
            }
            return;
        }
        try (var ps = c.prepareStatement("""
                UPDATE vault_entries SET category_id=?, title=?, website=?, encrypted_login=?,
                    encrypted_password=?, encrypted_note=?, crypto_version=?, updated_at=?
                WHERE id=?
                """)) {
            bind(ps, crypto, id, data, date);
            Database.requireOne(ps.executeUpdate());
        }
    }

    private void bind(PreparedStatement ps, Crypto crypto, UUID id, EntryData data, LocalDate date)
            throws SQLException {
        categoryId(ps, 1, data.category());
        ps.setString(2, data.title());
        ps.setString(3, data.website());
        ps.setString(4, crypto.encrypt(id, LOGIN, data.login()));
        ps.setString(5, crypto.encrypt(id, PASSWORD, data.password()));
        ps.setString(6, crypto.encrypt(id, NOTE, data.note()));
        ps.setInt(7, Crypto.VERSION);
        ps.setString(8, date.toString());
        ps.setString(9, id.toString());
    }

    public void delete(Connection c, UUID id) throws SQLException {
        try (var ps = c.prepareStatement("DELETE FROM vault_entries WHERE id=?")) {
            ps.setString(1, id.toString());
            Database.requireOne(ps.executeUpdate());
        }
    }
}
