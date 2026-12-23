package kg.ecla.shadowvault.model;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import kg.ecla.shadowvault.service.PasswordGenerator.Group;

/** Device preferences never contain vault content or user-supplied strings. */
public record Preferences(Theme theme, Accent accent, Motion motion, boolean rounded, boolean landscape, boolean liveScenery,
                          Density density, int textSize, boolean showColumns, Home home, Sort sort, boolean preview,
                          boolean showWebsites, boolean showCounts, boolean hideOwner, Avatar avatar,
                          int lockMinutes, boolean lockMinimized, int clipboardSeconds, int revealSeconds,
                          int length, Set<Group> groups) {
    public enum Theme {
        GLASS, OBSIDIAN, MIDNIGHT, GRAPHITE, PEARL, EMERALD, AURORA, DUSK, GLACIER, SOLSTICE;
        public boolean light() { return this == PEARL || this == GLACIER || this == SOLSTICE; }
    }
    public enum Accent { AUTO, MINT, BLUE, LILAC, ROSE, AMBER }
    public enum Motion { GLIDE, FADE, OFF }
    public enum Density { COMPACT, REGULAR, ROOMY }
    public enum Home { DASHBOARD, ALL_ITEMS, SECURE_NOTES, FAVORITES }
    public enum Sort { TITLE, REVERSE_TITLE, UPDATED, CREATED, CATEGORY }
    public enum Avatar { INITIAL, MOUNTAIN, MOON, STAR, DIAMOND }

    public static final List<Integer> LOCK_TIMES = List.of(1, 2, 5, 10, 15, 30);
    public static final List<Integer> COPY_TIMES = List.of(5, 10, 15, 20, 30, 60);
    public static final List<Integer> REVEAL_TIMES = List.of(5, 10, 15, 30);
    public static final Preferences DEFAULT = new Preferences(Theme.GLASS, Accent.AUTO, Motion.GLIDE,
            true, true, true, Density.REGULAR, 14, false, Home.ALL_ITEMS, Sort.TITLE, true, true, true,
            false, Avatar.INITIAL, 10, false, 20, 10, 20, EnumSet.allOf(Group.class));

    public boolean largeText() { return textSize >= 16; }

    public Preferences {
        groups = Set.copyOf(groups);
        if (textSize < 13 || textSize > 17 || groups.isEmpty() || length < 8 || length > 64 || !LOCK_TIMES.contains(lockMinutes)
                || !COPY_TIMES.contains(clipboardSeconds) || !REVEAL_TIMES.contains(revealSeconds)) {
            throw new IllegalArgumentException("Unsupported preference.");
        }
    }
}
