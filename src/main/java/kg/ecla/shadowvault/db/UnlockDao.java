package kg.ecla.shadowvault.db;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import kg.ecla.shadowvault.model.UnlockMethod;
import kg.ecla.shadowvault.security.Crypto;
import kg.ecla.shadowvault.db.UserDao.Owner;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Device-only key envelopes. Never copied by VACUUM INTO or written to an external factor. */
public final class UnlockDao {
    private final Path profile;

    public UnlockDao(Database db) { profile = db.vaultFile().getParent(); }

    private Path file(UnlockMethod method) {
        return profile.resolve(".shadow-vault-" + (method == UnlockMethod.GOOGLE ? "google" : "file") + "-v1");
    }

    private static byte[] binding(Owner owner, UnlockMethod method) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            hash.update(("shadow-vault:unlock:v1:" + method + "\0").getBytes(UTF_8));
            hash.update(owner.username().getBytes(UTF_8));
            hash.update((byte) 0);
            hash.update(owner.verifier().getBytes(UTF_8));
            return hash.digest(owner.keySalt().getBytes(UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Set<UnlockMethod> linked(Owner owner) {
        var methods = EnumSet.noneOf(UnlockMethod.class);
        for (var method : UnlockMethod.values()) {
            try {
                read(owner, method);
                methods.add(method);
            } catch (IOException ignored) {
                // An absent, damaged or unrelated link cannot prevent password sign-in.
            }
        }
        return Set.copyOf(methods);
    }

    public record Link(String reference, byte[] header, byte[] sealed) {
        @Override public String toString() { return "Link[redacted]"; }
        public Crypto unlock(char[] pin, byte[] material) {
            return Crypto.unwrap(pin, material, header, sealed);
        }
    }

    private static void validate(UnlockMethod method, String ref) throws IOException {
        if (method == UnlockMethod.KEY_FILE ? !"file".equals(ref) : !ref.matches("[A-Za-z0-9_-]{1,256}"))
            throw new IOException("Invalid link.");
    }

    public Link read(Owner owner, UnlockMethod method) throws IOException {
        Path path = file(method);
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new IOException("No link.");
        byte[] data;
        try (var in = Files.newInputStream(path, NOFOLLOW_LINKS)) { data = in.readNBytes(349); }
        int header = data.length - Crypto.WRAPPED_LENGTH;
        if (header <= 32 || header > 288 || !MessageDigest.isEqual(binding(owner, method), Arrays.copyOf(data, 32)))
            throw new IOException("Invalid link.");
        String ref = new String(data, 32, header - 32, UTF_8);
        validate(method, ref);
        return new Link(ref, Arrays.copyOf(data, header), Arrays.copyOfRange(data, header, data.length));
    }

    public byte[] prepare(Owner owner, UnlockMethod method, String ref, Crypto crypto,
                          char[] pin, byte[] material) throws IOException {
        validate(method, ref);
        byte[] header = ByteBuffer.allocate(32 + ref.length()).put(binding(owner, method)).put(ref.getBytes(UTF_8)).array();
        byte[] sealed = crypto.wrap(pin, material, header);
        return ByteBuffer.allocate(header.length + sealed.length).put(header).put(sealed).array();
    }

    public void save(UnlockMethod method, byte[] envelope) throws IOException {
        Path tmp = Files.createTempFile(profile, ".shadow-vault-link-", ".tmp");
        try {
            Files.write(tmp, envelope);
            Files.move(tmp, file(method), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public void remove(UnlockMethod method) throws IOException {
        Files.deleteIfExists(file(method));
    }
}
