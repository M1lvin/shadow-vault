package kg.ecla.shadowvault.service;

import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordToolsTest {
    @Test void filteredAlphabetAndEntropyFollowTheSameRules() {
        var digits = java.util.EnumSet.of(PasswordGenerator.Group.DIGITS);
        assertEquals(24.0, PasswordGenerator.entropyBits(8, digits, true), 1e-9);
        assertEquals(Math.log(1e8) / Math.log(2), PasswordGenerator.entropyBits(8, digits, false), 1e-9);
        var groups = java.util.EnumSet.allOf(PasswordGenerator.Group.class);
        for (int size : new int[]{8, 16, 64}) {
            String result = PasswordGenerator.generate(size, groups, true);
            assertEquals(size, result.length());
            assertFalse(result.matches(".*[0Oo1Il].*"));
            for (var group : groups) assertTrue(result.chars().anyMatch(ch -> group.alphabet().indexOf(ch) >= 0));
        }
    }

    @Test void everyNonemptyGroupSelectionAtAllRequiredLengths() {
        var all = Group.values();
        for (int mask = 1; mask < (1 << all.length); mask++) {
            var groups = EnumSet.noneOf(Group.class);
            for (int i = 0; i < all.length; i++) if ((mask & (1 << i)) != 0) groups.add(all[i]);
            for (int length : List.of(8, 20, 64)) {
                String result = PasswordGenerator.generate(length, groups);
                assertEquals(length, result.length());
                assertTrue(result.chars().allMatch(ch -> groups.stream()
                        .anyMatch(group -> group.alphabet().indexOf(ch) >= 0)));
                assertTrue(groups.stream().allMatch(group -> result.chars()
                        .anyMatch(ch -> group.alphabet().indexOf(ch) >= 0)));
            }
        }
    }

    @Test void invalidParametersAndRejectedCandidate() {
        var groups = EnumSet.of(Group.UPPER, Group.LOWER);
        for (int length : List.of(7, 65)) {
            assertThrows(IllegalArgumentException.class, () -> PasswordGenerator.generate(length, groups));
        }
        assertThrows(IllegalArgumentException.class, () -> PasswordGenerator.generate(20, EnumSet.noneOf(Group.class)));
        var calls = new AtomicInteger();
        assertEquals("AAAAAAAa", PasswordGenerator.generate(8, groups,
                bound -> calls.incrementAndGet() == 16 ? 26 : 0));
        assertEquals(16, calls.get());
        Thread.currentThread().interrupt();
        try {
            assertThrows(java.util.concurrent.CancellationException.class,
                    () -> PasswordGenerator.generate(8, groups, bound -> fail("Cancelled before generating")));
        } finally {
            Thread.interrupted();
        }
    }

    @Test void weaknessReasonsUseCodePointsAndFullRepeatingBlocks() {
        assertEquals(List.of("Shorter than 12 characters.", "Matches a common password example."),
                PasswordAudit.weaknesses("PaSsWoRd"));
        assertEquals(List.of("Repeating pattern."), PasswordAudit.weaknesses("abcabcabcabcabcabc"));
        assertEquals(List.of("Repeating pattern."), PasswordAudit.weaknesses("😀".repeat(12)));
        assertEquals(List.of("Shorter than 12 characters.", "Repeating pattern."), PasswordAudit.weaknesses("😀".repeat(6)));
        assertTrue(PasswordAudit.weaknesses("abcabcabcabcabX").isEmpty());
        assertTrue(PasswordAudit.weaknesses("").isEmpty());
    }
}
