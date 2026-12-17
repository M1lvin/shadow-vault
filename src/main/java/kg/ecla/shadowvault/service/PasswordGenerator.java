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
        return generate(length, groups, RandomSource.INSTANCE::nextInt);
    }

    static String generate(int length, Set<Group> groups, IntUnaryOperator index) {
        if (length < 8 || length > 64) throw new IllegalArgumentException("Enter a length from 8 to 64.");
        if (groups.isEmpty()) throw new IllegalArgumentException("Select at least one character group.");
        var selected = EnumSet.copyOf(groups);
        var alphabet = new StringBuilder();
        for (Group group : selected) alphabet.append(group.alphabet());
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
