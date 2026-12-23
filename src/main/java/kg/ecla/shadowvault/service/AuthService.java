package kg.ecla.shadowvault.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import kg.ecla.shadowvault.db.Database;
import kg.ecla.shadowvault.db.UserDao;
import kg.ecla.shadowvault.db.UserDao.Owner;
import kg.ecla.shadowvault.security.PasswordHasher;
import kg.ecla.shadowvault.security.Session;

public final class AuthService {
    public record Status(boolean registered, long lockedUntil) {}
    public record Login(Session session, long lockedUntil) {}

    private final Database db;
    private final UserDao users;
    private final PasswordHasher hasher;
    private final Clock clock;
    private volatile Session active;
    private volatile long generation;

    public AuthService(Database db, UserDao users, PasswordHasher hasher, Clock clock) {
        this.db = db;
        this.users = users;
        this.hasher = hasher;
        this.clock = clock;
    }

    public Status status() throws SQLException {
        return db.transaction(c -> users.owner(c)
                .map(u -> new Status(true, u.lockedUntil()))
                .orElse(new Status(false, 0)));
    }

    private static String username(String input) {
        String name = input.strip();
        if (name.isEmpty() || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ValidationException("username", "Enter a username of 1–64 characters.");
        }
        return name;
    }

    public void register(String input, char[] password, char[] confirmation) throws SQLException {
        try {
            String name = username(input);
            if (Character.codePointCount(password, 0, password.length) < 8 || password.length > 1024) {
                throw new ValidationException("password", "Use at least 8 characters, up to 1,024.");
            }
            if (!Arrays.equals(password, confirmation)) {
                throw new ValidationException("confirmation", "The passwords do not match.");
            }
            db.transaction(c -> {
                if (users.owner(c).isPresent()) throw new IllegalStateException("Account already exists.");
                users.create(c, name, hasher.hash(password), hasher.newSalt(), clock.instant());
                return null;
            });
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(confirmation, '\0');
        }
    }

    // A failed attempt is a normal result so its counter commits.
    public Login login(String input, char[] password) throws SQLException {
        long started = generation;
        try {
            requireLocked();
            String name = username(input);
            if (password.length == 0 || password.length > 1024) {
                throw new ValidationException("password", "Enter your master password (up to 1,024 characters).");
            }
            Attempt attempt = db.transaction(c -> verify(c, name, password));
            if (attempt.owner() == null) return new Login(null, attempt.until());
            Owner owner = attempt.owner();
            Session session = new Session(owner.username(), hasher.unlock(password, owner.keySalt()));
            synchronized (this) {
                if (generation != started || active != null || Thread.currentThread().isInterrupted()) {
                    session.close();
                    throw new CancellationException();
                }
                active = session;
            }
            return new Login(session, 0);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private record Attempt(Owner owner, long until) {}

    private Attempt verify(Connection c, String name, char[] password) throws SQLException {
        Owner owner = users.owner(c).orElseThrow();
        if (owner.lockedUntil() > clock.millis()) return new Attempt(null, owner.lockedUntil());
        if (owner.authRounds() != PasswordHasher.ITERATIONS || owner.keyRounds() != PasswordHasher.ITERATIONS
                || owner.verifier().startsWith(owner.keySalt() + ":")) {
            throw new SecurityException("Unsupported KDF data.");
        }
        hasher.validateKeySalt(owner.keySalt());
        boolean correct = hasher.verify(password, owner.verifier());
        if (!correct || !name.equals(owner.username())) {
            int failures = owner.lockedUntil() > 0 ? 1 : owner.failures() + 1;
            long until = failures == 5 ? clock.millis() + 30_000 : 0;
            users.attempts(c, failures, until);
            return new Attempt(null, until);
        }
        users.attempts(c, 0, 0);
        return new Attempt(owner, 0);
    }

    void requireLocked() {
        if (active != null) throw new IllegalStateException("Already unlocked.");
    }

    public boolean isCurrent(Session session) {
        return session != null && session == active && session.isOpen();
    }

    public synchronized void logout() {
        generation++;
        if (active != null) active.close();
        active = null;
    }
}
