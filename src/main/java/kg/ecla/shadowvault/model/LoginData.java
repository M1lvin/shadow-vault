package kg.ecla.shadowvault.model;

public record LoginData(String title, String website, Category category,
                        String login, String password, String note) {
    @Override public String toString() { return "LoginData[redacted]"; }
}
