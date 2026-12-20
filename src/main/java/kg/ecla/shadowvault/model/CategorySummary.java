package kg.ecla.shadowvault.model;

public record CategorySummary(Category category, String description, int total, int notes, boolean legacyDefault) {
    public CategorySummary(Category category, String description, int total, int notes) {
        this(category, description, total, notes, false);
    }

    @Override public String toString() { return category.name(); }
}
