package kg.ecla.shadowvault.controller;

import java.util.SplittableRandom;
import javafx.geometry.Point2D;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.*;
import javafx.scene.shape.ArcType;
import javafx.scene.text.*;
import kg.ecla.shadowvault.model.AccountMap.Kind;

/** Local drawing assets for the map. All geometry here is in logical pixels. */
final class MapArt {
    static final Color BLUE = Color.web("#66cfff"), LILAC = Color.web("#be9bff"),
            GOLD = Color.web("#ffbf72"), RED = Color.web("#ff7886"), MINT = Color.web("#64e5bf");
    private static final Color INK = Color.web("#080c14"), SILVER = Color.web("#e5eaf5");
    private static final Color[] TONES = {Color.web("#84aaff"), LILAC, MINT, Color.web("#feaa91"),
            Color.web("#ef9fce"), BLUE};
    private static final Font TITLE = Font.font("Inter", FontWeight.SEMI_BOLD, 13);
    private static final Font LETTER = Font.font("Inter", FontWeight.SEMI_BOLD, 20);
    private static final Font STEP = Font.font("Inter", FontWeight.BOLD, 11);
    private static final Paint SHADOW = glow(Color.BLACK, .83);

    private MapArt() {}

    static Color tint(Color color, double alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    private static Paint glow(Color c, double alpha) {
        return new RadialGradient(0, 0, .5, .5, .5, true, CycleMethod.NO_CYCLE,
                new Stop(0, tint(c, alpha)), new Stop(.55, tint(c, alpha * .4)), new Stop(1, tint(c, 0)));
    }

    /** The backdrop is independent of the viewport transform and only changes on resize. */
    static void sky(GraphicsContext g, double w, double h) {
        g.clearRect(0, 0, w, h);
        var random = new SplittableRandom(2907);
        g.setFill(glow(Color.web("#2b70a5"), .18));
        g.fillOval(0, 0, w * .92, h * .9);
        g.setFill(glow(Color.web("#5c428e"), .16));
        g.fillOval(w * .28, h * .2, w * .72, h * .8);
        for (int i = 0; i < w * h / 620; i++) {
            double x = random.nextDouble() * w, y = random.nextDouble() * h;
            double light = random.nextDouble();
            double size = .65 + light * light * 1.05;
            g.setFill(tint(SILVER, .055 + .28 * Math.pow(light, 5)));
            g.fillOval(x, y, size, size);
            if (light > .988) {
                g.setFill(glow(BLUE, .18));
                g.fillOval(x - 6, y - 6, 14, 14);
            }
        }
    }

    static void orbits(GraphicsContext g, double zoom, boolean focused) {
        g.save();
        g.scale(1, focused ? 1 : .91);
        g.setStroke(tint(SILVER, .085));
        g.setLineWidth(.85 / zoom);
        for (var r : new double[]{111, 204, 305, 420}) {
            if (r == 204) g.setLineDashes(1.5, 6);
            else g.setLineDashes();
            g.strokeOval(-r, -r, 2 * r, 2 * r);
        }
        g.setLineDashes();
        g.setLineWidth(1 / zoom);
        for (int i = 0; i < 120; i++) {
            if (i % 5 != 0 && zoom < .6) continue;
            double a = Math.PI * i / 60;
            double dx = Math.cos(a), dy = Math.sin(a);
            double n = i % 15 == 0 ? 12 : i % 5 == 0 ? 6 : 2;
            g.setStroke(tint(SILVER, i % 5 == 0 ? .22 : .13));
            g.strokeLine(246 * dx, 246 * dy, (246 + n) * dx, (246 + n) * dy);
        }
        g.restore();
    }

    record Badge(String title, double width, String letter, Glyph icon, Color tone, Paint glass, Paint rim) {
        static Badge make(String title, String name, Text measure) {
            measure.setFont(TITLE);
            int n = name.codePointCount(0, name.length());
            measure.setText(name);
            if (measure.getLayoutBounds().getWidth() > 123) {
                int lo = 0, hi = n;
                while (hi - lo > 1) {
                    int mid = (hi + lo) / 2;
                    measure.setText(name.substring(0, name.offsetByCodePoints(0, mid)) + "…");
                    if (measure.getLayoutBounds().getWidth() > 123) hi = mid;
                    else lo = mid;
                }
                measure.setText(name.substring(0, name.offsetByCodePoints(0, lo)) + "…");
            }
            var icon = ItemCells.symbolFor(title, false);
            var tone = icon == null ? TONES[Math.floorMod(title.hashCode(), TONES.length)] : switch (icon) {
                case MAIL, TRAVEL -> BLUE;
                case MUSIC, LAYERS -> LILAC;
                case CARD, STUDY -> MINT;
                case CLOUD -> TONES[0];
                case CODE -> SILVER;
                default -> TONES[3];
            };
            var base = INK.interpolate(tone, .10);
            var glass = new LinearGradient(.3, 0, .69, 1, true, CycleMethod.NO_CYCLE,
                    new Stop(0, base.interpolate(tone, .32)), new Stop(.48, base),
                    new Stop(.78, INK.interpolate(tone, .065)), new Stop(1, base.interpolate(tone, .16)));
            var rim = new LinearGradient(.25, 0, .7, 1, true, CycleMethod.NO_CYCLE,
                    new Stop(0, tone.interpolate(Color.WHITE, .55)), new Stop(.35, tint(tone, .53)),
                    new Stop(.74, tint(tone, .14)), new Stop(1, tint(tone, .78)));
            return new Badge(measure.getText(), measure.getLayoutBounds().getWidth(), ItemCells.initial(title),
                    icon, tone, glass, rim);
        }
    }

    static int labelY(Point2D p, boolean active) {
        return (p.getY() < -70 ? -1 : 1) * (active ? 59 : 46);
    }

    static void medallion(GraphicsContext g, Badge badge, double scale, boolean active, boolean hot,
                          boolean alert, boolean loss, int distance, double reveal) {
        var accent = loss && active ? RED : distance > 0 ? GOLD : active ? BLUE : badge.tone();
        g.save();
        double radius = active ? 33 : hot ? 29 : 26;
        if (active || hot || distance > 0) {
            g.setFill(glow(accent, (active ? .46 : .29) * reveal));
            g.fillOval(-85, -85, 170, 170);
        }
        g.setFill(SHADOW);
        g.fillOval(-radius - 15, -radius - 8, radius * 2 + 30, radius * 2 + 30);
        if (active) {
            g.setStroke(tint(accent, .47));
            g.setLineWidth(1);
            g.strokeOval(-40,-40,80,80);
            for (int i = 0; i < 4; i++) {
                g.strokeArc(-43,-43,86,86, i * 90 + 34, 22, ArcType.OPEN);
            }
        }
        g.scale(radius / 26, radius / 26);
        g.setFill(badge.glass());
        g.fillOval(-26,-26,52,52);
        if (active || distance > 0) {
            g.setFill(tint(accent, .14 * reveal));
            g.fillOval(-26,-26,52,52);
        }
        g.setLineWidth(1.15);
        g.setStroke(active || distance > 0 ? accent : badge.rim());
        g.strokeOval(-26,-26,52,52);
        g.setStroke(tint(Color.WHITE, .24));
        g.setLineWidth(.9);
        g.strokeArc(-23.5,-23.5,47,47, 80, 63, ArcType.OPEN);
        g.setStroke(tint(accent, .22));
        g.strokeArc(-23,-23,46,46, 250, 52, ArcType.OPEN);
        g.setFill(Color.WHITE);
        if (badge.icon() == null) {
            g.setFont(LETTER);
            g.fillText(badge.letter(), 0, 0);
        } else {
            g.save();
            g.translate(-10.5, -10.5);
            g.scale(1.31, 1.31);
            g.setStroke(active ? Color.WHITE : badge.tone().interpolate(Color.WHITE, .33));
            g.setLineWidth(1.5);
            g.beginPath();
            g.appendSVGPath(badge.icon().path());
            g.stroke();
            g.restore();
        }
        g.restore();
        if (scale < .42 && !active && !hot) return;
        g.save();
        double edge = Math.round(.73 * radius);
        g.translate(edge, edge);
        var flag = distance > 0 ? GOLD : alert ? GOLD : MINT;
        g.setFill(INK);
        g.fillOval(-10,-10,20,20);
        g.setFill(flag);
        g.fillOval(-8,-8,16,16);
        g.setFill(INK);
        g.setStroke(INK);
        g.setLineWidth(1.85);
        if (distance > 0) {
            g.setFont(STEP);
            g.fillText(Integer.toString(distance), 0, 0, 13);
        } else if (alert) {
            g.strokeLine(0,-4,0,0);
            g.fillOval(-1,2,2,2);
        } else {
            g.strokeLine(-3.5,0,-1,2.5);
            g.strokeLine(-1,2.5,3.5,-2.5);
        }
        g.restore();
    }

    static void routeTag(GraphicsContext g, Point2D p, Kind kind, Color color, double opacity) {
        double w = kind == Kind.SIGN_IN ? 54 : 68;
        g.save();
        g.setGlobalAlpha(opacity);
        g.translate(p.getX(), p.getY());
        g.setFill(INK.interpolate(color, .12));
        g.fillRoundRect(-w / 2, -10, w, 20, 15, 15);
        g.setStroke(tint(color, .44));
        g.setLineWidth(.9);
        g.strokeRoundRect(-w / 2, -10, w, 20, 15, 15);
        g.setFont(Font.font("Inter", FontWeight.MEDIUM, 11));
        g.setFill(color.interpolate(Color.WHITE, .32));
        g.fillText(kind.toString(), 0, 0);
        g.restore();
    }

    static void caption(GraphicsContext g, Badge badge, int y, boolean active, boolean hot,
                        double scale, Color accent) {
        if (scale <= .46 && !active && !hot) return;
        g.save();
        g.translate(0, y);
        double magnify = Math.clamp(.91 / scale, 1, 1.28);
        g.scale(magnify, magnify);
        double w = Math.min(130 / magnify, badge.width() + 18);
        g.setFill(active || hot ? INK.interpolate(accent, .15) : tint(INK, .82));
        g.fillRoundRect(-w / 2,-11,w,22,15,15);
        if (active || hot) {
            g.setStroke(tint(accent, .41));
            g.setLineWidth(.85);
            g.strokeRoundRect(-w / 2,-11,w,22,15,15);
        }
        g.setFill(active || hot ? Color.WHITE : SILVER);
        g.setFont(TITLE);
        g.fillText(badge.title(), 0, 0, w - 10);
        g.restore();
    }
}
