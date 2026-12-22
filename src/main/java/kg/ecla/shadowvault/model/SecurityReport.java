package kg.ecla.shadowvault.model;

import java.util.List;
import java.util.UUID;

public record SecurityReport(int checked, int weak, int reused, int reuseGroups, List<Finding> findings) {
    public SecurityReport { findings = List.copyOf(findings); }
    public int attention() { return findings.size(); }

    public record Finding(UUID id, String title, Category category, boolean weak, boolean reused, List<String> reasons) {
        public Finding { reasons = List.copyOf(reasons); }
    }
}
