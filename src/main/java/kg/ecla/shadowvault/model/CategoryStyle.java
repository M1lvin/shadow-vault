package kg.ecla.shadowvault.model;

/** Palette index zero and AUTO follow the built-in category defaults. */
public record CategoryStyle(int tone, Symbol symbol) {
    public enum Symbol { AUTO, FOLDER, PERSON, WORK, STUDY, HEART, GLOBE, KEY, CARD, CODE, HOME, MUSIC }
    public static final CategoryStyle DEFAULT = new CategoryStyle(0, Symbol.AUTO);

    public CategoryStyle {
        if (tone < 0 || tone > 6 || symbol == null) throw new IllegalArgumentException();
    }
}
