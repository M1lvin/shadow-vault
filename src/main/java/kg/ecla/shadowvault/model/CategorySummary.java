package kg.ecla.shadowvault.model;

public record CategorySummary(Category category, String description, int total, int notes) {
    @Override public String toString() { return category.name(); }
}
