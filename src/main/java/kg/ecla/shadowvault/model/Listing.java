package kg.ecla.shadowvault.model;

import java.util.List;
import java.util.Map;

public record Listing(List<Item> items, Map<Category, Integer> counts) {
    public int total() {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }
}
