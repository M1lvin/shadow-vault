package kg.ecla.shadowvault.model;

public record NoteData(String title, Category category, String note) implements EntryData {
    @Override public EntryType type() { return EntryType.NOTE; }
    @Override public String website() { return ""; }
    @Override public String login() { return ""; }
    @Override public String password() { return ""; }
    @Override public String toString() { return "NoteData[redacted]"; }
}
