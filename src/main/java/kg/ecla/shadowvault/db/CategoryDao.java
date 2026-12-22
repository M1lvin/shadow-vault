package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.CategorySummary;

public final class CategoryDao {
    static int checkedId(long id) throws SQLException {
        if (id <= 0 || id > Integer.MAX_VALUE) throw new SQLException("Unsupported category ID.");
        return (int) id;
    }

    public List<CategorySummary> summaries(Connection c) throws SQLException {
        var result = new ArrayList<CategorySummary>();
        try (var ps = c.prepareStatement("""
                SELECT c.id, c.name, c.description,
                       count(e.id) AS total, count(e.id) FILTER (WHERE e.entry_type = 'NOTE') AS notes
                FROM categories c LEFT JOIN vault_entries e ON e.category_id = c.id
                GROUP BY c.id ORDER BY c.id
                """); var rs = ps.executeQuery()) {
            while (rs.next()) {
                var category = new Category(checkedId(rs.getLong("id")), rs.getString("name"));
                String description = rs.getString("description");
                boolean legacyDefault = description == null &&
                        (category.id() == 4 && category.name().equals("Finance")
                        || category.id() == 5 && category.name().equals("Social"));
                result.add(new CategorySummary(category, description == null ? "" : description,
                        rs.getInt("total"), rs.getInt("notes"), legacyDefault));
            }
        }
        try (var ps = c.prepareStatement("""
                SELECT count(*), count(*) FILTER (WHERE entry_type = 'NOTE')
                FROM vault_entries WHERE category_id IS NULL
                """); var rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Cannot count unassigned items.");
            result.add(new CategorySummary(Category.NONE, "", rs.getInt(1), rs.getInt(2)));
        }
        return List.copyOf(result);
    }

    public Category insert(Connection c, String name, String description) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO categories(name, description) VALUES (?, ?) RETURNING id")) {
            ps.setString(1, name);
            ps.setString(2, description);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Category was not created.");
                return new Category(checkedId(rs.getLong(1)), name);
            }
        }
    }

    public Category update(Connection c, int id, String name, String description) throws SQLException {
        try (var ps = c.prepareStatement("UPDATE categories SET name = ?, description = ? WHERE id = ?")) {
            ps.setString(1, name);
            ps.setString(2, description);
            ps.setInt(3, id);
            Database.requireOne(ps.executeUpdate());
            return new Category(id, name);
        }
    }

    public void delete(Connection c, int id) throws SQLException {
        // The foreign key clears only category_id. Entry IDs and ciphertext stay unchanged.
        try (var ps = c.prepareStatement("DELETE FROM categories WHERE id = ?")) {
            ps.setInt(1, id);
            Database.requireOne(ps.executeUpdate());
        }
    }
}
