package kg.ecla.shadowvault.controller;

import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

// Two static fields of contour lines. Redraw only on resize.
final class Contours extends Region {
    private final Canvas canvas = new Canvas();

    Contours() {
        getChildren().add(canvas);
        setMouseTransparent(true);
    }

    @Override protected void layoutChildren() {
        double w = getWidth(), h = getHeight();
        canvas.setWidth(w);
        canvas.setHeight(h);
        var g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        g.setLineWidth(0.9);
        for (int side = 0; side < 2; side++) {
            g.save();
            if (side == 1) {
                g.translate(w, h);
                g.rotate(180);
            }
            for (int i = 0; i < 46; i++) {
                double t = i / 45.0;
                g.setStroke(Color.rgb(167, 139, 250, 0.035 + 0.22 * Math.sin(t * Math.PI)));
                g.beginPath();
                g.moveTo(-2, h * (0.12 + 0.76 * t));
                g.bezierCurveTo(w * 0.25, h * (0.15 + 0.7 * t),
                        w * (0.06 + 0.14 * t), h * (0.92 - 0.48 * t),
                        w * 0.55, h * (0.8 - 0.45 * t));
                g.stroke();
            }
            g.restore();
        }
    }
}
