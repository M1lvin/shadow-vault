package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.Item;
import kg.ecla.shadowvault.model.Listing;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.security.Crypto;

import static kg.ecla.shadowvault.security.Crypto.Field.*;

public final class EntryDao {
    public Listing list(Connection c, String query, Category filter) throws SQLException {
        Map<Category, Integer> counts = counts(c);
        List<Item> rows = new ArrayList<>();
        // instr treats percent, underscore and quotes as literal characters.
        try (var ps = c.prepareStatement("""
                SELECT e.id, e.title, coalesce(e.website, '') AS website,
                       e.created_at, e.updated_at, e.category_id, c.name
                FROM vault_entries e LEFT JOIN categories c ON e.category_id = c.id
                WHERE e.entry_type = 'LOGIN' AND (? OR e.category_id IS ?)
                AND (instr(lower(e.title), lower(?)) > 0 OR instr(lower(coalesce(e.website,'')), lower(?)) > 0)
                ORDER BY e.title COLLATE NOCASE, e.id
                """)) {
            ps.setBoolean(1, Category.ALL.equals(filter));
            categoryId(ps, 2, filter);
            ps.setString(3, query);
            ps.setString(4, query);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new Item(UUID.fromString(rs.getString("id")), rs.getString("title"),
                            rs.getString("website"), category(rs), LocalDate.parse(rs.getString("created_at")),
                            LocalDate.parse(rs.getString("updated_at"))));
                }
            }
        }
        return new Listing(List.copyOf(rows), counts);
    }

    private Map<Category, Integer> counts(Connection c) throws SQLException {
        var result = new LinkedHashMap<Category, Integer>();
        try (var ps = c.prepareStatement("""
                SELECT c.id AS category_id, c.name, count(e.id) AS n
                FROM categories c LEFT JOIN vault_entries e ON e.category_id = c.id AND e.entry_type = 'LOGIN'
                GROUP BY c.id ORDER BY c.id
                """); var rs = ps.executeQuery()) {
            while (rs.next()) result.put(category(rs), rs.getInt("n"));
        }
        try (var ps = c.prepareStatement("""
                SELECT count(*) FROM vault_entries WHERE entry_type = 'LOGIN' AND category_id IS NULL
                """); var rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Cannot count items.");
            result.put(Category.NONE, rs.getInt(1));
        }
        return result;
    }

    private Category category(ResultSet rs) throws SQLException {
        int id = rs.getInt("category_id");
        return rs.wasNull() ? Category.NONE : new Category(id, rs.getString("name"));
    }

    private void categoryId(PreparedStatement ps, int index, Category category) throws SQLException {
        if (category.id() == null) ps.setNull(index, Types.INTEGER);
        else ps.setInt(index, category.id());
    }

    public LoginData read(Connection c, Crypto crypto, UUID id) throws SQLException {
        try (var ps = c.prepareStatement("""
                SELECT e.title, coalesce(e.website, '') AS website, e.category_id, c.name,
                       e.encrypted_login, e.encrypted_password, e.encrypted_note, e.crypto_version
                FROM vault_entries e LEFT JOIN categories c ON e.category_id = c.id
                WHERE e.id = ? AND e.entry_type = 'LOGIN'
                """)) {
            ps.setString(1, id.toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Item not found.");
                int version = Math.toIntExact(rs.getLong("crypto_version"));
                return new LoginData(rs.getString("title"), rs.getString("website"), category(rs),
                        crypto.decrypt(id, LOGIN, rs.getString("encrypted_login"), version),
                        crypto.decrypt(id, PASSWORD, rs.getString("encrypted_password"), version),
                        crypto.decrypt(id, NOTE, rs.getString("encrypted_note"), version));
            }
        }
    }

    public void insert(Connection c, Crypto crypto, UUID id, LoginData data, LocalDate date) throws SQLException {
        try (var ps = c.prepareStatement("""
                INSERT INTO vault_entries(category_id,title,website,encrypted_login,encrypted_password,
                    encrypted_note,crypto_version,updated_at,id,created_at,entry_type)
                VALUES(?,?,?,?,?,?,?,?,?,?,'LOGIN')
                """)) {
            bind(ps, crypto, id, data, date);
            ps.setString(10, date.toString());
            Database.requireOne(ps.executeUpdate());
        }
    }

    public void update(Connection c, Crypto crypto, UUID id, LoginData data, LocalDate date) throws SQLException {
        try (var ps = c.prepareStatement("""
                UPDATE vault_entries SET category_id=?, title=?, website=?, encrypted_login=?,
                    encrypted_password=?, encrypted_note=?, crypto_version=?, updated_at=?
                WHERE id=? AND entry_type='LOGIN'
                """)) {
            bind(ps, crypto, id, data, date);
            Database.requireOne(ps.executeUpdate());
        }
    }

    private void bind(PreparedStatement ps, Crypto crypto, UUID id, LoginData data, LocalDate date)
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
        try (var ps = c.prepareStatement("DELETE FROM vault_entries WHERE id=? AND entry_type='LOGIN'")) {
            ps.setString(1, id.toString());
            Database.requireOne(ps.executeUpdate());
        }
    }
}
