package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import static kg.ecla.shadowvault.db.Database.execute;

final class SchemaMigrator {
    private SchemaMigrator() {}

    static void migrate(Connection c) throws SQLException {
        int version;
        try (var ps = c.prepareStatement("PRAGMA user_version"); var rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Missing schema version.");
            version = rs.getInt(1);
        }
        if (version == 1 || version == 2) {
            if (version == 2) {
                try (var ps = c.prepareStatement("SELECT id, encrypted_link, crypto_version FROM account_links LIMIT 0")) {
                    ps.executeQuery().close();
                }
            }
            try (var ps = c.prepareStatement("""
                    SELECT count(*) FROM sqlite_schema WHERE type='table'
                    AND name IN ('users','categories','activity_log','vault_entries')
                    """); var rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 4) throw new SQLException("Incomplete schema.");
            }
            try (var ps = c.prepareStatement("PRAGMA foreign_key_check"); var rs = ps.executeQuery()) {
                if (rs.next()) throw new SQLException("Broken foreign keys.");
            }
            return;
        }
        if (version != 0) throw new SQLException("Unsupported schema version.");
        try (var ps = c.prepareStatement("SELECT 1 FROM sqlite_schema LIMIT 1"); var rs = ps.executeQuery()) {
            if (rs.next()) throw new SQLException("Unrecognized existing database.");
        }

        execute(c, """
                CREATE TABLE users (
                    id INTEGER PRIMARY KEY CHECK(id = 1),
                    username TEXT NOT NULL CHECK(length(username) BETWEEN 1 AND 64),
                    password_hash TEXT NOT NULL,
                    key_salt TEXT NOT NULL,
                    auth_iterations INTEGER NOT NULL CHECK(auth_iterations = 600000),
                    key_iterations INTEGER NOT NULL CHECK(key_iterations = 600000),
                    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK(failed_attempts BETWEEN 0 AND 5),
                    locked_until_epoch_ms INTEGER NOT NULL DEFAULT 0 CHECK(locked_until_epoch_ms >= 0),
                    CHECK((failed_attempts = 5) = (locked_until_epoch_ms > 0))
                ) STRICT
                """);
        execute(c, """
                CREATE TABLE categories (
                    id INTEGER PRIMARY KEY CHECK(id > 0),
                    name TEXT NOT NULL UNIQUE CHECK(length(name) BETWEEN 1 AND 64),
                    description TEXT
                ) STRICT
                """);
        execute(c, """
                CREATE TABLE vault_entries (
                    id TEXT NOT NULL PRIMARY KEY CHECK(length(id) = 36),
                    category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
                    entry_type TEXT NOT NULL CHECK(entry_type IN ('LOGIN', 'NOTE')),
                    title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 120),
                    website TEXT CHECK(length(website) <= 2048),
                    encrypted_login TEXT NOT NULL,
                    encrypted_password TEXT NOT NULL,
                    encrypted_note TEXT NOT NULL,
                    crypto_version INTEGER NOT NULL CHECK(crypto_version = 1),
                    created_at TEXT NOT NULL CHECK(length(created_at) = 10),
                    updated_at TEXT NOT NULL CHECK(length(updated_at) = 10)
                ) STRICT
                """);
        execute(c, """
                CREATE TABLE activity_log (
                    id INTEGER PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id),
                    event_type TEXT NOT NULL,
                    created_at TEXT NOT NULL
                ) STRICT
                """);
        execute(c, "CREATE INDEX entries_by_category ON vault_entries(category_id)");
        try (var ps = c.prepareStatement("INSERT INTO categories(name) VALUES (?)")) {
            for (String name : List.of("Personal", "Work", "Education")) {
                ps.setString(1, name);
                Database.requireOne(ps.executeUpdate());
            }
        }
        execute(c, "PRAGMA user_version = 1");
    }
}
