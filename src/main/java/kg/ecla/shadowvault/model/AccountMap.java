package kg.ecla.shadowvault.model;

import java.util.*;

/** A provider points at an account that relies on it. No credentials are retained here. */
public final class AccountMap {
    public enum Kind {
        SIGN_IN("Sign-in"), RECOVERY("Recovery");
        private final String label;
        Kind(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public record Account(UUID id, String title, Category category) {}

    public record Link(UUID provider, UUID account, Kind kind) {
        public Link {
            Objects.requireNonNull(provider);
            Objects.requireNonNull(account);
            Objects.requireNonNull(kind);
            if (provider.equals(account)) throw new IllegalArgumentException("Choose two different accounts.");
        }
    }

    public record Impact(UUID id, int steps, Link via) {}

    private final List<Account> accounts;
    private final Map<UUID, Account> byId = new HashMap<>();
    private final List<Link> links;
    private final Map<UUID, List<Link>> incoming = new HashMap<>(), outgoing = new HashMap<>();
    private final Map<UUID, SecurityReport.Finding> findings = new HashMap<>();

    public AccountMap(List<Account> accounts, List<Link> links, SecurityReport report) {
        this.accounts = List.copyOf(accounts);
        this.links = List.copyOf(links);
        for (var item : accounts) {
            if (byId.put(item.id(), item) != null)
                throw new IllegalArgumentException("Invalid map account.");
        }
        var seen = new HashSet<Link>();
        for (var link : links) {
            if (!byId.containsKey(link.provider()) || !byId.containsKey(link.account()) || !seen.add(link))
                throw new IllegalArgumentException("Invalid map link.");
            incoming.computeIfAbsent(link.account(), _ -> new ArrayList<>()).add(link);
            outgoing.computeIfAbsent(link.provider(), _ -> new ArrayList<>()).add(link);
        }
        incoming.replaceAll((_, rows) -> List.copyOf(rows));
        outgoing.replaceAll((_, rows) -> List.copyOf(rows));
        report.findings().forEach(row -> findings.put(row.id(), row));
    }

    public List<Account> accounts() { return accounts; }
    public List<Link> links() { return links; }
    public Account account(UUID id) { return byId.get(id); }
    public SecurityReport.Finding finding(UUID id) { return findings.get(id); }
    public List<Link> incoming(UUID id) { return incoming.getOrDefault(id, List.of()); }
    public List<Link> outgoing(UUID id) { return outgoing.getOrDefault(id, List.of()); }

    /** Shortest known downstream paths. Alternative ways in may still work. */
    public List<Impact> impact(UUID origin) {
        if (!byId.containsKey(origin)) throw new IllegalArgumentException("Unknown account.");
        Set<UUID> visited = new HashSet<>();
        var paths = new ArrayList<Impact>();
        visited.add(origin);
        paths.add(new Impact(origin, 0, null));
        for (int i = 0; i < paths.size(); i++) {
            var current = paths.get(i);
            for (var edge : outgoing(current.id())) {
                if (visited.add(edge.account()))
                    paths.add(new Impact(edge.account(), current.steps() + 1, edge));
            }
        }
        return List.copyOf(paths.subList(1, paths.size()));
    }
}
