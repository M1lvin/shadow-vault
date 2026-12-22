package kg.ecla.shadowvault.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Listing(List<Item> items, List<CategorySummary> groups, boolean notesOnly,
                      Map<Category, Integer> favoriteCounts) {
    public Listing(List<Item> items, List<CategorySummary> groups, boolean notesOnly) {
        this(items, groups, notesOnly, Map.of());
    }

    public Listing withItems(List<Item> rows) {
        return new Listing(rows, groups, notesOnly, favoriteCounts);
    }

    public Map<Category, Integer> counts() {
        var result = new LinkedHashMap<Category, Integer>();
        for (var group : groups) {
            result.put(group.category(), notesOnly ? group.notes() : group.total());
        }
        return result;
    }

    public int total() {
        return notesOnly ? noteCount() : itemCount();
    }

    public int itemCount() { return groups.stream().mapToInt(CategorySummary::total).sum(); }
    public int noteCount() { return groups.stream().mapToInt(CategorySummary::notes).sum(); }
}
