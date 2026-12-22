package kg.ecla.shadowvault.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.SecurityReport;
import kg.ecla.shadowvault.model.SecurityReport.Finding;

final class PasswordAudit {
    private static final Set<String> COMMON = Set.of("password", "password123", "12345678",
            "123456789", "qwerty123", "letmein", "admin123", "iloveyou", "correcthorsebatterystaple");

    private final List<Observation> rows = new ArrayList<>();
    private final HashMap<String, Integer> frequencies = new HashMap<>();

    void accept(UUID id, String title, Category category, String password) {
        rows.add(new Observation(id, title, category, password));
        if (!password.isEmpty()) frequencies.merge(password, 1, Integer::sum);
    }

    SecurityReport report() {
        int weak = 0;
        int reused = 0;
        var findings = new ArrayList<Finding>();
        for (var row : rows) {
            var reasons = new ArrayList<>(weaknesses(row.password()));
            boolean isWeak = !reasons.isEmpty();
            if (isWeak) weak++;
            if (row.password().isEmpty()) reasons.add("Missing password in stored login.");
            int count = frequencies.getOrDefault(row.password(), 0);
            if (count > 1) {
                reused++;
                reasons.add("Used in " + count + " items.");
            }
            if (!reasons.isEmpty()) findings.add(new Finding(row.id(), row.title(), row.category(), isWeak, count > 1, reasons));
        }
        int groups = (int) frequencies.values().stream().filter(count -> count > 1).count();
        return new SecurityReport(rows.size(), weak, reused, groups, findings);
    }

    void clear() {
        rows.clear();
        frequencies.clear();
    }

    static List<String> weaknesses(String password) {
        if (password.isEmpty()) return List.of();
        var reasons = new ArrayList<String>();
        int[] points = password.codePoints().toArray();
        try {
            if (points.length < 12) reasons.add("Shorter than 12 characters.");
            if (COMMON.contains(password.toLowerCase(Locale.ROOT))) {
                reasons.add("Matches a common password example.");
            }
            if (repeating(points)) reasons.add("Repeating pattern.");
            return reasons;
        } finally {
            java.util.Arrays.fill(points, 0);
        }
    }

    private static boolean repeating(int[] points) {
        for (int block = 1; block <= 3 && block * 2 <= points.length; block++) {
            if (points.length % block != 0) continue;
            int i = block;
            while (i < points.length && points[i] == points[i % block]) i++;
            if (i == points.length) return true;
        }
        return false;
    }

    private record Observation(UUID id, String title, Category category, String password) {
        @Override public String toString() { return "Observation[redacted]"; }
    }
}
