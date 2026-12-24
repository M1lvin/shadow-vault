package kg.ecla.shadowvault.security;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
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

    @Override
    public synchronized void close() {
        if (key != null) Arrays.fill(key, (byte) 0);
        key = null;
    }
}
