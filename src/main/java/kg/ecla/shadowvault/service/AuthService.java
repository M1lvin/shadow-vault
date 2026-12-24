package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Set;
import kg.ecla.shadowvault.db.UnlockDao;
import kg.ecla.shadowvault.model.UnlockMethod;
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
    private final UnlockDao links;
    private final PasswordHasher hasher;
    private final Clock clock;
    private volatile Session active;
    private volatile long generation;

    public AuthService(Database db, UserDao users, PasswordHasher hasher, Clock clock) {
        this.db = db;
        this.users = users;
        this.links = personalBuild() ? new UnlockDao(db) : null;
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
            Session session = new Session(owner.username(), hasher.unlock(password, owner.keySalt()), true);
            return activate(started, session);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private record Attempt(Owner owner, long until) {}

    private Attempt verify(Connection c, String name, char[] password) throws SQLException {
        Owner owner = users.owner(c).orElseThrow();
        if (owner.lockedUntil() > clock.millis()) return new Attempt(null, owner.lockedUntil());
        validate(owner);
        boolean correct = hasher.verify(password, owner.verifier());
        if (!correct || !name.equals(owner.username())) {
            return rejected(c, owner);
        }
        users.attempts(c, 0, 0);
        return new Attempt(owner, 0);
    }

    private Attempt rejected(Connection connection, Owner owner) throws SQLException {
        int failures = owner.lockedUntil() > 0 ? 1 : owner.failures() + 1;
        long until = failures == 5 ? clock.millis() + 30_000 : 0;
        users.attempts(connection, failures, until);
        return new Attempt(null, until);
    }

    private void validate(Owner owner) {
        if (owner.authRounds() != PasswordHasher.ITERATIONS || owner.keyRounds() != PasswordHasher.ITERATIONS
                || owner.verifier().startsWith(owner.keySalt() + ":")) {
            throw new SecurityException("Unsupported KDF data.");
        }
        hasher.validateVerifier(owner.verifier());
        hasher.validateKeySalt(owner.keySalt());
    }

    private synchronized Login activate(long started, Session session) {
        if (generation != started || active != null || Thread.currentThread().isInterrupted()) {
            session.close();
            throw new CancellationException();
        }
        active = session;
        return new Login(session, 0);
    }

    // Only the personal build may read or persist a device key envelope.
    // A missing or unreadable build marker always falls back to password-only sign-in.
    private static boolean personalBuild() {
        try (var in = AuthService.class.getResourceAsStream("edition.txt")) {
            return in != null && "personal".equals(new String(in.readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8).strip());
        } catch (IOException ignored) {
            return false;
        }
    }

    public boolean allowsDeviceLinks() { return links != null; }

    private void requireDeviceLinks() {
        if (!allowsDeviceLinks()) throw new SecurityException("This edition requires the master password.");
    }

    public Set<UnlockMethod> linked() throws SQLException {
        if (!allowsDeviceLinks()) return Set.of();
        Owner owner = db.transaction(c -> users.owner(c).orElseThrow());
        return links.linked(owner);
    }

    private void current(Session session) {
        if (!isCurrent(session) || Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private static void checkPin(char[] pin) {
        boolean valid = pin.length >= 8 && pin.length <= 16;
        for (char digit : pin) valid &= digit >= '0' && digit <= '9';
        if (!valid) throw new ValidationException("pin", "Enter an 8–16 digit PIN.");
    }

    private static boolean predictable(char[] pin) {
        for (int period = 1; period <= 4; period++) {
            boolean repeats = true;
            for (int i = period; i < pin.length; i++) repeats &= pin[i] == pin[i - period];
            if (repeats) return true;
        }
        boolean up = true, down = true;
        for (int i = 1; i < pin.length; i++) {
            up &= (pin[i] - pin[i - 1] + 10) % 10 == 1;
            down &= (pin[i - 1] - pin[i] + 10) % 10 == 1;
        }
        return up || down;
    }

    // Only the master password authorizes adding or removing a device link.
    public long configure(Session session, char[] password, char[] pin, UnlockMethod method, UnlockFactor factor)
            throws SQLException, IOException, InterruptedException {
        byte[] material = new byte[32];
        try {
            requireDeviceLinks();
            current(session);
            if (factor != null) {
                if (method != factor.method()) throw new IllegalArgumentException();
                checkPin(pin);
                if (predictable(pin)) throw new ValidationException("pin", "Avoid sequences and repeated digits.");
                if (Arrays.equals(password, pin)) throw new ValidationException("pin", "Choose a different PIN.");
            }
            if (password.length == 0 || password.length > 1024)
                throw new ValidationException("password", "Enter your master password.");
            var attempt = db.transaction(c -> verify(c, session.username(), password));
            Arrays.fill(password, '\0');
            if (attempt.owner() == null) {
                if (attempt.until() > 0) return attempt.until();
                throw new ValidationException("password", "Incorrect master password.");
            }
            current(session);
            if (factor == null) {
                links.remove(method);
            } else {
                new SecureRandom().nextBytes(material);
                String ref = factor.create(material);
                current(session);
                byte[] envelope = links.prepare(attempt.owner(), method, ref, session.crypto(), pin, material);
                current(session);
                links.save(method, envelope);
            }
            return 0;
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(pin, '\0');
            Arrays.fill(material, (byte) 0);
        }
    }

    public Login unlock(UnlockFactor factor, char[] pin) throws SQLException, IOException, InterruptedException {
        long started = generation;
        byte[] material = null;
        try {
            requireDeviceLinks();
            requireLocked();
            checkPin(pin);
            var owner = db.transaction(c -> users.owner(c).orElseThrow());
            if (owner.lockedUntil() > clock.millis()) return new Login(null, owner.lockedUntil());
            validate(owner);
            var link = links.read(owner, factor.method());
            material = factor.read(link.reference());
            if (generation != started || Thread.currentThread().isInterrupted()) throw new CancellationException();
            var crypto = link.unlock(pin, material);
            boolean transferred = false;
            try {
                // No SQLite transaction or UI lock is held while waiting for the browser.
                var result = db.transaction(c -> {
                    if (generation != started || !owner.equals(users.owner(c).orElseThrow()))
                        throw new CancellationException();
                    if (crypto == null) return rejected(c, owner);
                    users.checkKey(c, crypto);
                    users.attempts(c, 0, 0);
                    return new Attempt(owner, 0);
                });
                if (result.owner() == null) return new Login(null, result.until());
                var login = activate(started, new Session(owner.username(), crypto, false));
                transferred = true;
                return login;
            } finally {
                if (!transferred && crypto != null) crypto.close();
            }
        } finally {
            if (material != null) Arrays.fill(material, (byte) 0);
            Arrays.fill(pin, '\0');
        }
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
