package kg.ecla.shadowvault.model;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import static kg.ecla.shadowvault.model.DashboardLayout.Block.*;

/** An omitted block is hidden. Every visible block has exactly one position. */
public record DashboardLayout(List<Block> counters, List<Block> left, List<Block> right, boolean below) {
    public enum Area { COUNTERS, LEFT, RIGHT }
    public enum Block {
        LOGINS, NOTES, STARS, FAVORITES, RECENT, SECURITY, BACKUP, ACTIONS, CATEGORIES;

        public boolean counter() { return this == LOGINS || this == NOTES || this == STARS; }
    }

    public static final DashboardLayout DEFAULT = new DashboardLayout(
            List.of(LOGINS, NOTES, STARS), List.of(FAVORITES, RECENT), List.of(SECURITY, BACKUP), false);

    public DashboardLayout {
        counters = List.copyOf(counters);
        left = List.copyOf(left);
        right = List.copyOf(right);
        var seen = EnumSet.noneOf(Block.class);
        validate(counters, true, seen);
        validate(left, false, seen);
        validate(right, false, seen);
    }

    private static void validate(List<Block> blocks, boolean counters, EnumSet<Block> seen) {
        for (var block : blocks) {
            if (!seen.add(block) || block.counter() != counters)
                throw new IllegalArgumentException("Invalid dashboard block placement.");
        }
    }

    public List<Block> in(Area area) {
        return switch (area) {
            case COUNTERS -> counters;
            case LEFT -> left;
            case RIGHT -> right;
        };
    }

    public boolean contains(Block block) {
        return counters.contains(block) || left.contains(block) || right.contains(block);
    }

    public DashboardLayout without(Block block) {
        return new DashboardLayout(except(counters, block), except(left, block), except(right, block), below);
    }

    private static List<Block> except(List<Block> source, Block block) {
        return source.stream().filter(b -> b != block).toList();
    }

    /** Target index is the final position, including when moving within the same column. */
    public DashboardLayout place(Block block, Area area, int index) {
        var rest = without(Objects.requireNonNull(block));
        var target = new ArrayList<>(rest.in(area));
        target.add(Math.min(index, target.size()), block);
        return new DashboardLayout(area == Area.COUNTERS ? target : rest.counters,
                area == Area.LEFT ? target : rest.left, area == Area.RIGHT ? target : rest.right, below);
    }

    public DashboardLayout flipCounters() {
        return new DashboardLayout(counters, left, right, !below);
    }
}
