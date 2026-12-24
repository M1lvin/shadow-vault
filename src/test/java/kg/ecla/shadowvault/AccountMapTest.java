package kg.ecla.shadowvault;

import java.nio.file.Path;
import java.sql.*;
import java.time.Clock;
import java.util.*;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.model.AccountMap.Link;
import kg.ecla.shadowvault.security.Session;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static kg.ecla.shadowvault.model.AccountMap.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class AccountMapTest {
    @TempDir Path temp;
    private AppContext app;
    private Session session;
    private UUID a, b, c, d;

    private Session login() throws Exception {
        return app.auth.login("Demo", "sample passphrase".toCharArray()).session();
    }

    private void open() throws Exception {
        app = new AppContext(temp.resolve("vault.db"), Clock.systemUTC());
        if (!app.initialize().registered())
            app.auth.register("Demo", "sample passphrase".toCharArray(), "sample passphrase".toCharArray());
        session = login();
    }

    private LoginData demo(String title) {
        return new LoginData(title, "", Category.NONE, "demo", "sample", "");
    }

    @BeforeEach void start() throws Exception {
        open();
        a = app.vault.create(session, demo("One"));
        b = app.vault.create(session, demo("Two"));
        c = app.vault.create(session, demo("Two"));
        d = app.vault.create(session, demo("Four"));
    }

    @AfterEach void close() throws Exception {
        app.close();
        assertTrue(app.awaitClosed(10));
    }

    private String scalar(String sql) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + temp.resolve("vault.db").toUri())) {
            try (var ps = connection.prepareStatement(sql); var rows = ps.executeQuery()) {
                assertTrue(rows.next());
                return rows.getString(1);
            }
        }
    }

    @Test void impactIsDirectedAndCountsEachReachableLoginOnce() throws Exception {
        var vault = app.vault;
        for (var link : List.of(new Link(a, b, SIGN_IN), new Link(b, c, RECOVERY),
                new Link(c, a, RECOVERY), new Link(a, b, RECOVERY), new Link(d, c, SIGN_IN)))
            vault.addLink(session, link);
        var map = vault.accountMap(session);
        assertEquals(4, map.accounts().size());
        assertEquals(5, map.links().size());
        assertEquals("1", scalar("SELECT COUNT(DISTINCT length(encrypted_link)) FROM account_links"));
        assertEquals(2, map.outgoing(a).size());
        assertEquals(1, map.incoming(a).size());
        assertEquals(List.of(b, c), map.impact(a).stream().map(AccountMap.Impact::id).toList());
        assertEquals(List.of(1, 2), map.impact(a).stream().map(AccountMap.Impact::steps).toList());
        assertEquals(3, map.impact(d).size());
        assertTrue(map.finding(b).reused());
        assertEquals(5, vault.accountMap(session).links().size());
        vault.removeLink(session, new Link(a, b, SIGN_IN));
        assertEquals(4, vault.accountMap(session).links().size());
    }

    @Test void encryptedLinksFollowRenameDeletionAndBothBackupVersions() throws Exception {
        var before = temp.resolve("original.db");
        var after = temp.resolve("linked.db");
        var link = new Link(a, b, SIGN_IN);
        assertTrue(app.vault.accountMap(session).links().isEmpty());
        assertEquals("1", scalar("PRAGMA user_version"));
        app.backup.create(session, before);
        app.vault.addLink(session, link);
        assertEquals("2", scalar("PRAGMA user_version"));
        String payload = scalar("SELECT encrypted_link FROM account_links");
        assertFalse(payload.contains(a.toString()) || payload.contains(b.toString()) || payload.contains("SIGN_IN"));
        app.vault.update(session, b, demo("Renamed"));
        app.backup.create(session, after);
        close();
        open();
        var map = app.vault.accountMap(session);
        assertEquals("Renamed", map.account(b).title());
        assertEquals(List.of(link), map.links());
        app.vault.delete(session, b);
        assertTrue(app.vault.accountMap(session).links().isEmpty());
        app.backup.restore(session, after);
        session = login();
        assertEquals(List.of(link), app.vault.accountMap(session).links());
        app.backup.restore(session, before);
        session = login();
        assertEquals("1", scalar("PRAGMA user_version"));
        assertTrue(app.vault.accountMap(session).links().isEmpty());
        assertEquals("Two", app.vault.accountMap(session).account(b).title());
    }

    @Test void badEndpointsDuplicatesAndOldSessionsAreRejected() throws Exception {
        var note = app.vault.create(session, new NoteData("Sample note", Category.NONE, "demo"));
        assertEquals(4, app.vault.accountMap(session).accounts().size());
        assertThrows(IllegalArgumentException.class, () -> new Link(a, a, SIGN_IN));
        assertThrows(SQLException.class, () -> app.vault.addLink(session, new Link(a, note, RECOVERY)));
        assertThrows(SQLException.class, () -> app.vault.addLink(session, new Link(UUID.randomUUID(), a, SIGN_IN)));
        assertEquals("1", scalar("PRAGMA user_version"));
        var link = new Link(a, b, RECOVERY);
        app.vault.addLink(session, link);
        assertThrows(SQLException.class, () -> app.vault.addLink(session, link));
        app.auth.logout();
        assertThrows(IllegalStateException.class, () -> app.vault.accountMap(session));
        assertThrows(IllegalStateException.class, () -> app.vault.removeLink(session, link));
        assertThrows(IllegalStateException.class, () -> app.vault.addLink(session, new Link(c, d, SIGN_IN)));
    }

    @Test void damagedLinkCannotSilentlyDeleteAnAccount() throws Exception {
        app.vault.addLink(session, new Link(a, b, SIGN_IN));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + temp.resolve("vault.db").toUri())) {
            try (var ps = db.prepareStatement("UPDATE account_links SET encrypted_link='broken'")) { ps.executeUpdate(); }
        }
        assertThrows(SecurityException.class, () -> app.vault.accountMap(session));
        assertThrows(SecurityException.class, () -> app.vault.delete(session, b));
        assertEquals(demo("Two"), app.vault.read(session, b));
        assertThrows(SQLException.class, () -> app.backup.create(session, temp.resolve("bad.db")));
    }
}
