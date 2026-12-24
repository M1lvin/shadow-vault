package kg.ecla.shadowvault.db;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import kg.ecla.shadowvault.security.Crypto;
import kg.ecla.shadowvault.security.PasswordHasher;

final class SnapshotValidator {
    private SnapshotValidator() {}

    static long check(Path path) throws SQLException {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + path.toUri() + "?mode=ro")) {
            Database.execute(c, "PRAGMA trusted_schema = OFF");
            int schemaVersion = scalar(c, "PRAGMA user_version");
            var expected = switch (schemaVersion) {
                case 1 -> Expected.ORIGINAL;
                case 2 -> Expected.WITH_MAP;
                default -> throw new SQLException("Unsupported vault schema.");
            };
            if (!schema(c).equals(expected)) {
                throw new SQLException("Unsupported vault schema.");
            }
            try (var ps = c.prepareStatement("PRAGMA integrity_check"); var rs = ps.executeQuery()) {
                if (!rs.next() || !"ok".equals(rs.getString(1)) || rs.next()) {
                    throw new SQLException("Vault integrity check failed.");
                }
            }
            try (var ps = c.prepareStatement("PRAGMA foreign_key_check"); var rs = ps.executeQuery()) {
                if (rs.next()) throw new SQLException("Broken vault references.");
            }
            try (var ps = c.prepareStatement("PRAGMA journal_mode"); var rs = ps.executeQuery()) {
                if (!rs.next() || !"delete".equalsIgnoreCase(rs.getString(1))) {
                    throw new SQLException("Expected a standalone vault snapshot.");
                }
            }
            if (scalar(c, "SELECT count(*) FROM users") != 1) throw new SQLException("Expected one vault owner.");
            var user = new UserDao().owner(c).orElseThrow(() -> new SQLException("Missing vault owner."));
            if (user.authRounds() != PasswordHasher.ITERATIONS || user.keyRounds() != PasswordHasher.ITERATIONS
                    || user.username().isBlank() || user.username().length() > 64
                    || !user.username().equals(user.username().strip())
                    || user.username().codePoints().anyMatch(Character::isISOControl)
                    || user.verifier().startsWith(user.keySalt() + ":")) {
                throw new SQLException("Invalid owner metadata.");
            }
            var hasher = new PasswordHasher();
            hasher.validateVerifier(user.verifier());
            hasher.validateKeySalt(user.keySalt());
            checkCategories(c);
            checkEntries(c);
            if (schemaVersion == 2) AccountMapDao.validateSnapshot(c);
            return user.lockedUntil();
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw new SQLException("Invalid snapshot metadata.", e);
        }
    }

    private static int scalar(Connection c, String sql) throws SQLException {
        try (var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Missing vault metadata.");
            return rs.getInt(1);
        }
    }

    private static Map<String, String> schema(Connection c) throws SQLException {
        var result = new HashMap<String, String>();
        try (var ps = c.prepareStatement("SELECT type, name, sql FROM sqlite_schema");
             var rs = ps.executeQuery()) {
            while (rs.next()) result.put(rs.getString(1) + ":" + rs.getString(2), rs.getString(3));
        }
        return result;
    }

    private static void checkCategories(Connection c) throws SQLException {
        try (var ps = c.prepareStatement("SELECT id, name FROM categories"); var rs = ps.executeQuery()) {
            while (rs.next()) {
                CategoryDao.checkedId(rs.getLong("id"));
                String name = rs.getString("name");
                if (name.isBlank() || name.indexOf('\0') >= 0) throw new SQLException("Invalid category.");
            }
        }
    }

    private static void checkEntries(Connection c) throws SQLException {
        try (var ps = c.prepareStatement("""
                SELECT id, crypto_version, encrypted_login, encrypted_password, encrypted_note,
                       created_at, updated_at, entry_type, title, coalesce(website, '') AS website
                FROM vault_entries
                """); var rs = ps.executeQuery()) {
            while (rs.next()) {
                String id = rs.getString(1);
                if (!UUID.fromString(id).toString().equals(id)) throw new SQLException("Invalid item ID.");
                int version = rs.getInt(2);
                for (int field = 3; field <= 5; field++) Crypto.validateEnvelope(rs.getString(field), version);
                LocalDate.parse(rs.getString("created_at"));
                LocalDate.parse(rs.getString("updated_at"));
                String title = rs.getString("title");
                String website = rs.getString("website");
                if (title.isBlank() || title.indexOf('\0') >= 0 || website.indexOf('\0') >= 0
                        || ("NOTE".equals(rs.getString("entry_type")) && !website.isEmpty())) {
                    throw new SQLException("Invalid item metadata.");
                }
            }
        }
    }

    private static final class Expected {
        private static final Map<String, String> ORIGINAL = create(false);
        private static final Map<String, String> WITH_MAP = create(true);

        private static Map<String, String> create(boolean withMap) {
            try (var c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
                SchemaMigrator.migrate(c);
                if (withMap) AccountMapDao.createTable(c);
                return schema(c);
            } catch (SQLException e) {
                throw new IllegalStateException("Cannot prepare the vault schema.", e);
            }
        }
    }
}
