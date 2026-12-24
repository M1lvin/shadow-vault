package kg.ecla.shadowvault.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CancellationException;
import kg.ecla.shadowvault.model.AccountMap.Kind;
import kg.ecla.shadowvault.model.AccountMap.Link;
import kg.ecla.shadowvault.security.Crypto;

import static kg.ecla.shadowvault.security.Crypto.Field.MAP_LINK;

/** Each row has its own random ID. Both endpoints and the relationship are encrypted. */
public final class AccountMapDao {
    static void createTable(Connection c) throws SQLException {
        Database.execute(c, """
                CREATE TABLE account_links (
                    id TEXT NOT NULL PRIMARY KEY CHECK(length(id) = 36),
                    encrypted_link TEXT NOT NULL,
                    crypto_version INTEGER NOT NULL CHECK(crypto_version = 1)
                ) STRICT
                """);
        Database.execute(c, "PRAGMA user_version = 2");
    }

    private static boolean enabled(Connection c) throws SQLException {
        try (var ps = c.prepareStatement("PRAGMA user_version"); var rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Missing schema version.");
            return switch (rs.getInt(1)) {
                case 1 -> false;
                case 2 -> true;
                default -> throw new SQLException("Unsupported vault schema.");
            };
        }
    }

    private static UUID uuid(String value) {
        var id = UUID.fromString(value);
        if (!id.toString().equals(value)) throw new IllegalArgumentException("Invalid ID.");
        return id;
    }

    // Backup inspection checks the envelope without the owner's password.
    static void validateSnapshot(Connection c) throws SQLException {
        rows(c, null);
    }

    private static Map<Link, UUID> rows(Connection c, Crypto crypto) throws SQLException {
        var links = new LinkedHashMap<Link, UUID>();
        if (!enabled(c)) return links;
        try (var ps = c.prepareStatement("SELECT id, encrypted_link, crypto_version FROM account_links ORDER BY id");
             var rs = ps.executeQuery()) {
            while (rs.next()) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                var id = uuid(rs.getString(1));
                String payload = rs.getString(2);
                int version = Math.toIntExact(rs.getLong(3));
                if (payload.length() > 256) throw new SQLException("Invalid map link.");
                if (crypto == null) {
                    try { Crypto.validateEnvelope(payload, version); }
                    catch (SecurityException e) { throw new SQLException("Invalid encrypted link.", e); }
                    continue;
                }
                var parts = crypto.decrypt(id, MAP_LINK, payload, version).split(":", -1);
                if (parts.length != 3) throw new SQLException("Invalid map link.");
                Kind kind = switch (parts[2]) {
                    case "S" -> Kind.SIGN_IN;
                    case "R" -> Kind.RECOVERY;
                    default -> throw new SQLException("Unknown link type.");
                };
                var link = new Link(uuid(parts[0]), uuid(parts[1]), kind);
                if (links.put(link, id) != null) throw new SQLException("Duplicate map link.");
            }
        } catch (IllegalArgumentException e) {
            throw new SQLException("Invalid map metadata.");
        }
        return links;
    }

    public List<Link> list(Connection c, Crypto crypto) throws SQLException {
        return List.copyOf(rows(c, crypto).keySet());
    }

    public void add(Connection c, Crypto crypto, Link link) throws SQLException {
        try (var ps = c.prepareStatement("SELECT COUNT(*) FROM vault_entries WHERE entry_type='LOGIN' AND id IN (?,?)")) {
            ps.setString(1, link.provider().toString());
            ps.setString(2, link.account().toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 2) throw new SQLException("Two saved logins required.");
            }
        }
        if (rows(c, crypto).containsKey(link)) throw new SQLException("Duplicate map link.");
        if (!enabled(c)) createTable(c);
        UUID id = UUID.randomUUID();
        // Equal-length records keep the access type out of ciphertext lengths.
        String value = link.provider() + ":" + link.account() + ":" + (link.kind() == Kind.SIGN_IN ? "S" : "R");
        try (var ps = c.prepareStatement("INSERT INTO account_links(id,encrypted_link,crypto_version) VALUES(?,?,?)")) {
            ps.setString(1, id.toString());
            ps.setString(2, crypto.encrypt(id, MAP_LINK, value));
            ps.setInt(3, Crypto.VERSION);
            Database.requireOne(ps.executeUpdate());
        }
    }

    public void remove(Connection c, Crypto crypto, Link link) throws SQLException {
        var id = rows(c, crypto).get(link);
        if (id == null) throw new SQLException("Missing map link.");
        delete(c, id);
    }

    public void detach(Connection c, Crypto crypto, UUID item) throws SQLException {
        for (var row : rows(c, crypto).entrySet()) {
            if (row.getKey().account().equals(item) || row.getKey().provider().equals(item))
                delete(c, row.getValue());
        }
    }

    private static void delete(Connection c, UUID id) throws SQLException {
        try (var ps = c.prepareStatement("DELETE FROM account_links WHERE id = ?")) {
            ps.setString(1, id.toString());
            Database.requireOne(ps.executeUpdate());
        }
    }
}
