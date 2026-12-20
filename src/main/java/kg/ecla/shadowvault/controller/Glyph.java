package kg.ecla.shadowvault.controller;

import javafx.scene.shape.SVGPath;

/** Line icons in the same 16-unit grid as the sidebar. */
enum Glyph {
    PERSON("M11 4 A3 3 0 1 1 5 4 A3 3 0 1 1 11 4 Z M2 15 V14 Q2 10 8 10 Q14 10 14 14 V15"),
    WORK("M2 5 H14 Q16 5 16 7 V13 Q16 15 14 15 H2 Q0 15 0 13 V7 Q0 5 2 5 Z M5 5 V2 H11 V5 M0 8 Q8 12 16 8 M8 9 V11"),
    STUDY("M0 6 L8 2 L16 6 L8 10 Z M3 8 V12 Q8 16 13 12 V8 M16 6 V11"),
    FOLDER("M0 3 Q0 2 2 2 H6 L9 5 H15 Q16 5 16 6 V13 Q16 15 14 15 H2 Q0 15 0 13 Z M0 7 H16"),
    PIN("M4 1 H12 M5 1 V6 L2 10 H14 L11 6 V1 M8 10 V16"),
    PAPER("M2 0 H10 L15 5 V16 H2 Z M10 0 V5 H15 M5 9 H12 M5 12 H10"),
    SUN("M12 8 A4 4 0 1 1 4 8 A4 4 0 1 1 12 8 M8 0 V1 M15 8 H16 M8 15 V16 M0 8 H1 M2 2 L3 3 M13 3 L14 2 M13 13 L14 14 M2 14 L3 13"),
    MOON("M6 1 A7 7 0 1 0 15 10 A7 7 0 0 1 6 1 Z M12 1 V5 M10 3 H14"),
    GLOBE("M15 8 A7 7 0 1 1 1 8 A7 7 0 1 1 15 8 Z M8 1 Q2 8 8 15 Q14 8 8 1 M1 8 H15"),
    KEY("M7 11 A3.5 3.5 0 1 1 0 11 A3.5 3.5 0 1 1 7 11 M6 8.5 L14 0.5 M10 5 L13 8 M12 3 L15 6"),
    EYE("M0 8 Q8 -5 16 8 Q8 21 0 8 Z M10 8 A2 2 0 1 1 6 8 A2 2 0 1 1 10 8"),
    COPY("M7 5 H13 Q15 5 15 7 V13 Q15 15 13 15 H7 Q5 15 5 13 V7 Q5 5 7 5 Z M1 10 V3 Q1 1 3 1 H10"),
    EDIT("M1 15 L2 11 L12 1 L15 4 L5 14 Z M10 3 L13 6"),
    DELETE("M1 4 H15 M5 4 V1 H11 V4 M3 4 L4 15 H12 L13 4 M7 7 V12 M9 7 V12"),
    SHIELD("M8 0 L15 3 V7 Q15 12 8 16 Q1 12 1 7 V3 Z M5 8 L7 10 L11 6"),
    ALERT("M8 1 L16 15 H0 Z M8 6 V9 M8 12 V12.2"),
    STAR("M8 0 L10.5 5.3 L16 6.1 L12 10.1 L13 16 L8 13.1 L3 16 L4 10.1 L0 6.1 L5.5 5.3 Z"),
    HEART("M8 15 L2 9 C-3 3 4 -1 8 4 C12 -1 19 3 14 9 Z"),
    CARD("M2 2 H14 Q16 2 16 4 V12 Q16 14 14 14 H2 Q0 14 0 12 V4 Q0 2 2 2 Z M1 6 H15 M3 10 H6"),
    CODE("M4 4 L0 8 L4 12 M12 4 L16 8 L12 12 M10 1 L6 15"),
    HOME("M0 7 L8 0 L16 7 M2 6 V15 H6 V10 H10 V15 H14 V6"),
    MUSIC("M6 12 A3 2.5 0 1 1 0 12 A3 2.5 0 1 1 6 12 V3 L15 1 V10 A3 2.5 0 1 1 9 10 A3 2.5 0 1 1 15 10 M6 6 L15 4"),
    CLOCK("M15 8 A7 7 0 1 1 1 8 A7 7 0 1 1 15 8 M8 4 V8 L11 10"),
    UP("M2 10 L8 4 L14 10"),
    DOWN("M2 6 L8 12 L14 6"),
    CLOUD("M4 13 A4 4 0 0 1 3 5 A5 5 0 0 1 13 6 A3.5 3.5 0 0 1 13 13 Z M8 7 V16 M5 10 L8 7 L11 10"),
    AUTO("M8 0 Q8 8 0 8 Q8 8 8 16 Q8 8 16 8 Q8 8 8 0 Z"),
    CHECK("M2 8 L6 12 L14 4"),
    NEXT("M1 8 H15 M9 2 L15 8 L9 14"),
    BACK("M15 8 H1 M7 2 L1 8 L7 14");

    private final String path;

    Glyph(String path) { this.path = path; }

    SVGPath icon() {
        var shape = new SVGPath();
        shape.setContent(path);
        shape.getStyleClass().add("icon");
        return shape;
    }
}
