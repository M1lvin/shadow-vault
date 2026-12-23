package kg.ecla.shadowvault.controller;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.*;

/** The combination dial and the larger concentric contours share one optical axis. */
final class GlassArt {
    private GlassArt() {}

    static Canvas dial() {
        var icon = new Canvas(76, 76);
        icon.setId("vaultDial");
        icon.setMouseTransparent(true);
        var g = icon.getGraphicsContext2D();
        g.translate(38, 38);
        disc(g, 37, metal("#AFB4BC", "#35393F", "#090B10", "#686B71"));
        disc(g, 35.8, metal("#15171D", "#0A0B0E", "#373B42", "#454A54"));
        disc(g, 34, metal("#F9FAFD", "#7A8190", "#343741", "#DEE2EB"));
        disc(g, 32.5, metal("#343842", "#171A20", "#16181C", "#30343C"));
        for (int i = 0; i < 60; i++) {
            boolean major = i % 5 == 0;
            g.setStroke(Color.web(i == 0 ? "#73B9FF" : major ? "#ECEEF5" : "#8B8F98"));
            g.setLineWidth(major ? 1.8 : .8);
            g.strokeLine(0, -30, 0, major ? -24 : -27);
            g.rotate(6);
        }
        disc(g, 21, Color.web("#07090D"));
        disc(g, 19, metal("#FFFFFF", "#9A9FA9", "#656C79", "#F6F8FC"));
        disc(g, 17.6, metal("#6B717C", "#D8DBE2", "#CED2D9", "#9B9FA9"));
        g.setFill(Color.web("#141720"));
        g.fillOval(-5, -8, 10, 10);
        g.fillRoundRect(-2.5, -2, 5, 10, 3, 3);
        return icon;
    }

    private static void disc(GraphicsContext g, double r, Paint finish) {
        g.setFill(finish);
        g.fillOval(-r, -r, r * 2, r * 2);
    }

    private static LinearGradient metal(String a, String b, String c, String d) {
        return new LinearGradient(0, 0, .8, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(a)), new Stop(.4, Color.web(b)),
                new Stop(.67, Color.web(c)), new Stop(1, Color.web(d)));
    }

    static void draw(GraphicsContext g, double width, double height, boolean full) {
        g.save();
        g.setFill(Color.web("#07080A"));
        g.fillRect(0, 0, width, height);
        g.translate(width * (full ? .5 : .78), height * .49);
        g.rotate(-34);
        double scale = full ? Math.max(width * .54, height * .72) : Math.min(width * .45, height * 1.9);
        g.scale(scale, scale * .79);
        for (int i = 0; i < 4; i++) {
            double radius = 1.22 - i * .235;
            g.setFill(new RadialGradient(0, 0, 0, 0, radius, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#07080A")), new Stop(.79, Color.web("#0D1015")),
                    new Stop(.95, Color.web("#1D222A")), new Stop(1, Color.web("#333942"))));
            g.fillOval(-radius, -radius, 2 * radius, 2 * radius);
            g.setFill(metal("#000103CB", "#090B0F10", "#060708EA", "#12151D55"));
            g.fillOval(-radius, -radius, 2 * radius, 2 * radius);
            g.setStroke(metal("#090A0C", "#AAB9D5", "#101317", "#566477"));
            g.setLineWidth(1.15 / scale);
            g.strokeOval(-radius, -radius, 2 * radius, 2 * radius);
            g.translate(.042, .021);
        }
        g.restore();
    }
}
