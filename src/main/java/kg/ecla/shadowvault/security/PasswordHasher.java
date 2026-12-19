package kg.ecla.shadowvault.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PasswordHasher {
    public static final int ITERATIONS = 600_000;
    private final SecureRandom random = new SecureRandom();

    public String newSalt() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    public String hash(char[] password) {
        String salt = newSalt();
        byte[] hash = derive(password, salt);
        try {
            return salt + ":" + Base64.getEncoder().encodeToString(hash);
        } finally {
            Arrays.fill(hash, (byte) 0);
        }
    }

    public boolean verify(char[] password, String stored) {
        byte[] expected = verifierHash(stored);
        try {
            byte[] actual = derive(password, stored.substring(0, 24));
            try {
                return MessageDigest.isEqual(expected, actual);
            } finally {
                Arrays.fill(actual, (byte) 0);
            }
        } finally {
            Arrays.fill(expected, (byte) 0);
        }
    }

    public Crypto unlock(char[] password, String keySalt) {
        return new Crypto(derive(password, keySalt));
    }

    public void validateKeySalt(String salt) {
        Arrays.fill(decode(salt, 16), (byte) 0);
    }

    public void validateVerifier(String stored) {
        Arrays.fill(verifierHash(stored), (byte) 0);
        validateKeySalt(stored.substring(0, 24));
    }

    private byte[] verifierHash(String stored) {
        if (stored == null || stored.length() != 69 || stored.charAt(24) != ':') {
            throw new SecurityException("Invalid verifier.");
        }
        return decode(stored.substring(25), 32);
    }

    private byte[] derive(char[] password, String salt) {
        var spec = new PBEKeySpec(password, decode(salt, 16), ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Key derivation failed.", e);
        } finally {
            spec.clearPassword();
        }
    }

    private byte[] decode(String encoded, int size) {
        if (encoded == null || encoded.length() > 44) throw new SecurityException("Invalid KDF data.");
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            if (bytes.length == size && Base64.getEncoder().encodeToString(bytes).equals(encoded)) {
                return bytes;
            }
            Arrays.fill(bytes, (byte) 0);
        } catch (IllegalArgumentException e) {
            throw new SecurityException("Invalid Base64 in KDF data.");
        }
        throw new SecurityException("Invalid KDF data.");
    }
}
