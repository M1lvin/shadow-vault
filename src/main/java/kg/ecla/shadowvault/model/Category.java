package kg.ecla.shadowvault.model;

public record Category(Integer id, String name) {
    public static final Category ALL = new Category(-1, "All categories");
    public static final Category NONE = new Category(null, "Uncategorized");

    @Override public String toString() { return name; }
}
