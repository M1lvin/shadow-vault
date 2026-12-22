package kg.ecla.shadowvault.service;

import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.IntUnaryOperator;

public final class PasswordGenerator {
    public enum Group {
        UPPER("ABCDEFGHIJKLMNOPQRSTUVWXYZ"),
        LOWER("abcdefghijklmnopqrstuvwxyz"),
        DIGITS("0123456789"),
        SYMBOLS("!@#$%^&*()-_=+[]{}:,.?");

        private final String alphabet;

        Group(String alphabet) { this.alphabet = alphabet; }
        public String alphabet() { return alphabet; }
    }

    private PasswordGenerator() {}

    public static String generate(int length, Set<Group> groups) {
        return generate(length, groups, false);
    }

    public static String generate(int length, Set<Group> groups, boolean excludeSimilar) {
        return generate(length, groups, excludeSimilar, RandomSource.INSTANCE::nextInt);
    }

    private static String alphabet(Group group, boolean excludeSimilar) {
        return excludeSimilar ? group.alphabet().replaceAll("[0Oo1Il]", "") : group.alphabet();
    }

    // Count only strings containing every required group, by inclusion-exclusion.
    public static double entropyBits(int length, Set<Group> groups, boolean excludeSimilar) {
        if (length < 8 || length > 64 || groups.isEmpty()) throw new IllegalArgumentException();
        int[] sizes = groups.stream().mapToInt(g -> alphabet(g, excludeSimilar).length()).toArray();
        double count = 0;
        for (int subset = 1; subset < (1 << sizes.length); subset++) {
            int size = 0;
            for (int i = 0; i < sizes.length; i++) if ((subset & (1 << i)) != 0) size += sizes[i];
            int omitted = sizes.length - Integer.bitCount(subset);
            count += (omitted % 2 == 0 ? 1 : -1) * Math.pow(size, length);
        }
        return Math.log(count) / Math.log(2);
    }

    static String generate(int length, Set<Group> groups, IntUnaryOperator index) {
        return generate(length, groups, false, index);
    }

    private static String generate(int length, Set<Group> groups, boolean excludeSimilar, IntUnaryOperator index) {
        if (length < 8 || length > 64) throw new IllegalArgumentException("Enter a length from 8 to 64.");
        if (groups.isEmpty()) throw new IllegalArgumentException("Select at least one character group.");
        var selected = EnumSet.copyOf(groups);
        var alphabet = new StringBuilder();
        for (Group group : selected) alphabet.append(alphabet(group, excludeSimilar));
        while (!Thread.currentThread().isInterrupted()) {
            var candidate = new StringBuilder(length);
            for (int i = 0; i < length; i++) candidate.append(alphabet.charAt(index.applyAsInt(alphabet.length())));
            if (selected.stream().allMatch(group -> candidate.chars().anyMatch(ch -> group.alphabet().indexOf(ch) >= 0))) {
                return candidate.toString();
            }
        }
        throw new CancellationException();
    }

    private static final class RandomSource {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }
}
