package kg.ecla.shadowvault.model;

// Only the selected entry has a decrypted model.
public sealed interface EntryData permits LoginData, NoteData {
    EntryType type();
    String title();
    Category category();
    String website();
    String login();
    String password();
    String note();
}
