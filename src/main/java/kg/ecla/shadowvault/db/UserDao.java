package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import kg.ecla.shadowvault.security.PasswordHasher;

public final class UserDao {
    public record Owner(String username, String verifier, String keySalt, long authRounds,
                        long keyRounds, int failures, long lockedUntil) {
        @Override public String toString() { return "Owner[redacted]"; }
    }

    public Optional<Owner> owner(Connection c) throws SQLException {
        try (var ps = c.prepareStatement("SELECT * FROM users WHERE id = 1");
             var rs = ps.executeQuery()) {
            if (!rs.next()) {
                try (var existing = c.prepareStatement("""
                        SELECT EXISTS(SELECT 1 FROM users) OR EXISTS(SELECT 1 FROM vault_entries)
                            OR EXISTS(SELECT 1 FROM activity_log)
                        """); var rows = existing.executeQuery()) {
                    if (!rows.next() || rows.getBoolean(1)) throw new SQLException("Missing vault owner.");
                }
                return Optional.empty();
            }
            return Optional.of(new Owner(rs.getString("username"), rs.getString("password_hash"),
                    rs.getString("key_salt"), rs.getLong("auth_iterations"), rs.getLong("key_iterations"),
                    rs.getInt("failed_attempts"), rs.getLong("locked_until_epoch_ms")));
        }
    }

    public void create(Connection c, String username, String verifier, String keySalt, Instant time)
            throws SQLException {
        try (var ps = c.prepareStatement("""
                INSERT INTO users(id, username, password_hash, key_salt, auth_iterations, key_iterations)
                VALUES (1, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, username);
            ps.setString(2, verifier);
            ps.setString(3, keySalt);
            ps.setInt(4, PasswordHasher.ITERATIONS);
            ps.setInt(5, PasswordHasher.ITERATIONS);
            Database.requireOne(ps.executeUpdate());
        }
        try (var ps = c.prepareStatement("INSERT INTO activity_log(user_id,event_type,created_at) VALUES (1,?,?)")) {
            ps.setString(1, "ACCOUNT_CREATED");
            ps.setString(2, time.toString());
            Database.requireOne(ps.executeUpdate());
        }
    }

    // A substituted device envelope must never supply an unrelated key to existing records.
    public void checkKey(Connection c, kg.ecla.shadowvault.security.Crypto crypto) throws SQLException {
        try (var ps = c.prepareStatement("SELECT id, encrypted_login, crypto_version FROM vault_entries LIMIT 1");
             var rows = ps.executeQuery()) {
            if (rows.next()) crypto.authenticateLogin(java.util.UUID.fromString(rows.getString(1)),
                    rows.getString(2), rows.getInt(3));
        }
    }

    public void attempts(Connection c, int failures, long until) throws SQLException {
        try (var ps = c.prepareStatement("""
                UPDATE users SET failed_attempts = ?, locked_until_epoch_ms = ? WHERE id = 1
                """)) {
            ps.setInt(1, failures);
            ps.setLong(2, until);
            Database.requireOne(ps.executeUpdate());
        }
    }
}
