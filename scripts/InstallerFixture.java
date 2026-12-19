import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import kg.ecla.shadowvault.AppContext;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.LoginData;
import kg.ecla.shadowvault.model.NoteData;

// Only used by the installer smoke test. Never included in the package.
public final class InstallerFixture {
    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getProperty("user.home"));
        Path ids = home.resolve("fixture-ids.txt");
        var app = new AppContext(home.resolve(".shadowvault/vault.db"), Clock.systemUTC());
        try {
            boolean registered = app.initialize().registered();
            boolean seed = args[0].equals("seed");
            if (seed == registered) throw new AssertionError("Unexpected fixture registration state.");
            if (seed) app.auth.register("Demo", password(), password());
            var session = app.auth.login("Demo", password()).session();
            if (session == null) throw new AssertionError("Fixture could not sign in.");
            var login = new LoginData("Installer fixture", "https://example.test", new Category(2, "Work"),
                    "demo fixture", "fictional login password", "");
            var note = new NoteData("Installer memo", Category.NONE, "Fictional note content.");
            if (seed) {
                Files.writeString(ids, app.vault.create(session, login) + "\n" + app.vault.create(session, note));
            } else {
                var entries = Files.readAllLines(ids);
                if (!login.equals(app.vault.read(session, UUID.fromString(entries.get(0))))
                        || !note.equals(app.vault.read(session, UUID.fromString(entries.get(1))))) {
                    throw new AssertionError("Fixture records changed.");
                }
            }
            System.out.println(seed ? "Fixture saved using bundled Java." : "Fixture login and note decrypted after reinstall.");
        } finally {
            app.close();
            if (!app.awaitClosed(10)) throw new AssertionError("The vault did not close.");
        }
    }

    private static char[] password() { return "temporary installation fixture".toCharArray(); }
}
