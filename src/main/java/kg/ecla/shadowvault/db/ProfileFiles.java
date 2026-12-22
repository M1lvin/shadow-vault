package kg.ecla.shadowvault.db;

import java.util.Locale;
import java.util.Set;

/** Local state beside the database. Never use these files as backup destinations. */
public final class ProfileFiles {
    public static final String PREFERENCES = ".preferences-v1";
    public static final String DASHBOARD = ".dashboard-v1";
    public static final String TOUR = ".tour-v1-complete";
    public static final String PINS = ".shadow-vault-sidebar-pins";
    public static final String LIBRARY = ".shadow-vault-library-v1";

    private static final Set<String> NAMES = Set.of(PREFERENCES, DASHBOARD, TOUR, PINS, LIBRARY);

    private ProfileFiles() {}

    static boolean reserved(String filename) {
        String name = filename.toLowerCase(Locale.ROOT);
        return NAMES.contains(name) || name.startsWith(".shadow-vault-")
                || (name.endsWith(".tmp") && (name.startsWith("prefs-") || name.startsWith("layout-")));
    }
}
