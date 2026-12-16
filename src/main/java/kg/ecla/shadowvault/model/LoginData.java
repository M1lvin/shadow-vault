package kg.ecla.shadowvault.model;

public record LoginData(String title, String website, Category category,
                        String login, String password, String note) implements EntryData {
    @Override public EntryType type() { return EntryType.LOGIN; }
    @Override public String toString() { return "LoginData[redacted]"; }
}
