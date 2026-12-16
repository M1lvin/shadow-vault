package kg.ecla.shadowvault;

import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import kg.ecla.shadowvault.security.PasswordHasher;
import org.junit.jupiter.api.Test;

import static kg.ecla.shadowvault.security.Crypto.Field.*;
import static org.junit.jupiter.api.Assertions.*;

class SecurityTest {
    private final PasswordHasher hasher = new PasswordHasher();

    @Test void saltedVerifierIsStrictAndWhitespaceMatters() {
        char[] password = " sample phrase ".toCharArray();
        String a = hasher.hash(password);
        String b = hasher.hash(password);
        assertNotEquals(a.substring(0, 24), b.substring(0, 24));
        assertTrue(a.matches("[A-Za-z0-9+/]{22}==:[A-Za-z0-9+/]{43}="));
        assertTrue(hasher.verify(password, a));
        assertFalse(hasher.verify("sample phrase".toCharArray(), a));
        assertThrows(SecurityException.class, () -> hasher.verify(password, "broken"));
        assertThrows(SecurityException.class, () -> hasher.verify(password, "!" + a.substring(1)));
        Arrays.fill(password, '\0');
    }

    @Test void gcmBindsRowAndColumnAndRejectsInvalidInput() {
        UUID id = UUID.randomUUID();
        try (var key = hasher.unlock("test only".toCharArray(), hasher.newSalt());
             var wrong = hasher.unlock("test only".toCharArray(), hasher.newSalt())) {
            String first = key.encrypt(id, LOGIN, "проверка");
            String second = key.encrypt(id, LOGIN, "проверка");
            assertNotEquals(first.substring(0, 16), second.substring(0, 16));
            assertEquals("проверка", key.decrypt(id, LOGIN, first, 1));
            assertEquals("", key.decrypt(id, NOTE, key.encrypt(id, NOTE, ""), 1));
            assertThrows(SecurityException.class, () -> wrong.decrypt(id, LOGIN, first, 1));
            assertThrows(SecurityException.class, () -> key.decrypt(id, NOTE, first, 1));
            assertThrows(SecurityException.class, () -> key.decrypt(UUID.randomUUID(), LOGIN, first, 1));
            assertThrows(SecurityException.class, () -> key.decrypt(id, LOGIN, first, 2));
            assertThrows(SecurityException.class, () -> key.decrypt(id, LOGIN, "%%%", 1));
            assertThrows(SecurityException.class, () -> key.decrypt(id, LOGIN, "AAAA", 1));
            byte[] broken = Base64.getDecoder().decode(first);
            broken[broken.length - 1] ^= 1;
            String badTag = Base64.getEncoder().encodeToString(broken);
            assertThrows(SecurityException.class, () -> key.decrypt(id, LOGIN, badTag, 1));
        }
    }
}
