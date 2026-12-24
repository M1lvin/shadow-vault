package kg.ecla.shadowvault.security;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.AEADBadTagException;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class Crypto implements AutoCloseable {
    public enum Field {
        LOGIN("encrypted_login"), PASSWORD("encrypted_password"), NOTE("encrypted_note"), MAP_LINK("encrypted_link");

        private final String column;

        Field(String column) {
            this.column = column;
        }
    }

    public static final int VERSION = 1;
    public static final int WRAPPED_LENGTH = 12 + 32 + 16;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final SecureRandom random = new SecureRandom();
    private byte[] key;

    // Takes ownership of the newly derived key.
    Crypto(byte[] key) {
        this.key = key;
    }

    private synchronized Cipher cipher(int mode, UUID id, Field field, byte[] input)
            throws GeneralSecurityException {
        if (key == null) throw new IllegalStateException("Vault is locked.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(TAG_BITS, input, 0, IV_BYTES));
        cipher.updateAAD(("shadow-vault:v1:" + id + ":" + field.column).getBytes(UTF_8));
        return cipher;
    }

    public String encrypt(UUID id, Field field, String value) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] plain = value.getBytes(UTF_8);
        try {
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, id, field, iv).doFinal(plain);
            byte[] result = ByteBuffer.allocate(IV_BYTES + sealed.length).put(iv).put(sealed).array();
            return Base64.getEncoder().encodeToString(result);
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Encryption failed.", e);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    public String decrypt(UUID id, Field field, String encoded, int version) {
        byte[] all = envelope(encoded, version);
        try {
            byte[] plain = cipher(Cipher.DECRYPT_MODE, id, field, all).doFinal(all, IV_BYTES, all.length - IV_BYTES);
            try {
                return new String(plain, UTF_8);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Field authentication failed.", e);
        }
    }

    public void authenticateLogin(UUID id, String encoded, int version) {
        byte[] all = envelope(encoded, version);
        try {
            byte[] plain = cipher(Cipher.DECRYPT_MODE, id, Field.LOGIN, all).doFinal(all, IV_BYTES, all.length - IV_BYTES);
            Arrays.fill(plain, (byte) 0);
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Vault key mismatch.", e);
        }
    }

    public static void validateEnvelope(String encoded, int version) {
        envelope(encoded, version);
    }

    private static byte[] envelope(String encoded, int version) {
        if (version != VERSION || encoded == null || encoded.length() > 65536) {
            throw new SecurityException("Unsupported field format.");
        }
        try {
            byte[] all = Base64.getDecoder().decode(encoded);
            if (all.length < IV_BYTES + TAG_BITS / 8 ||
                    !Base64.getEncoder().encodeToString(all).equals(encoded)) {
                throw new SecurityException("Invalid encrypted field.");
            }
            return all;
        } catch (IllegalArgumentException e) {
            throw new SecurityException("Invalid encrypted field.");
        }
    }

    // Each enrollment supplies a new 256-bit secret salt, kept off the device profile.
    private static Cipher wrappingCipher(int mode, char[] pin, byte[] material, byte[] aad, byte[] iv)
            throws GeneralSecurityException {
        if (material.length != 32) throw new SecurityException("Invalid factor.");
        var spec = new PBEKeySpec(pin, material, PasswordHasher.ITERATIONS, 256);
        try {
            byte[] wrappingKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            try {
                var cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, new SecretKeySpec(wrappingKey, "AES"), new GCMParameterSpec(TAG_BITS, iv, 0, IV_BYTES));
                cipher.updateAAD(aad);
                return cipher;
            } finally {
                Arrays.fill(wrappingKey, (byte) 0);
            }
        } finally {
            spec.clearPassword();
        }
    }

    public byte[] wrap(char[] pin, byte[] material, byte[] aad) {
        var iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            var cipher = wrappingCipher(Cipher.ENCRYPT_MODE, pin, material, aad, iv);
            synchronized (this) {
                if (key == null) throw new IllegalStateException("Vault is locked.");
                return ByteBuffer.allocate(WRAPPED_LENGTH).put(iv).put(cipher.doFinal(key)).array();
            }
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Could not protect the vault key.", e);
        }
    }

    public static Crypto unwrap(char[] pin, byte[] material, byte[] aad, byte[] envelope) {
        if (envelope.length != WRAPPED_LENGTH) throw new SecurityException("Invalid link.");
        try {
            var cipher = wrappingCipher(Cipher.DECRYPT_MODE, pin, material, aad, envelope);
            return new Crypto(cipher.doFinal(envelope, IV_BYTES, envelope.length - IV_BYTES));
        } catch (AEADBadTagException badFactor) {
            return null;
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Could not unlock the vault key.", e);
        }
    }

    @Override
    public synchronized void close() {
        if (key != null) Arrays.fill(key, (byte) 0);
        key = null;
    }
}
