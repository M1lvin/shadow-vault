package kg.ecla.shadowvault.controller;

import java.util.Random;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ObservableValue;
import javafx.stage.Stage;
import kg.ecla.shadowvault.model.Preferences;
import javafx.util.Duration;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.*;
import javafx.scene.shape.Rectangle;
import kg.ecla.shadowvault.model.Preferences.Theme;

/** Theme artwork shared by the picker, guided setup and sign-in panel. */
final class Landscape extends Region {
    enum Size { POSTER, BANNER, SWATCH }

    private final Canvas canvas = new Canvas();
    private final Canvas sky = new Canvas();
    private final Timeline breeze = new Timeline(new KeyFrame(Duration.millis(65), _ -> drift()));
    private final ObservableValue<Boolean> showing = sceneProperty()
            .flatMap(javafx.scene.Scene::windowProperty)
            .flatMap(w -> w instanceof Stage stage ? stage.showingProperty().and(stage.iconifiedProperty().not())
                    : w.showingProperty()).orElse(false);
    private boolean moving;
    private Color accent;
    private final Rectangle clip = new Rectangle();
    private final Size size;
    private Theme theme;
    private boolean rounded;
    private double lastWidth, lastHeight;

    Landscape(Size size, Theme theme, boolean rounded) {
        this.size = size;
        getChildren().add(canvas);
        if (size != Size.SWATCH) {
            sky.setManaged(false);
            sky.setVisible(false);
            getChildren().add(sky);
            breeze.setCycleCount(Timeline.INDEFINITE);
            showing.subscribe(_ -> syncMotion());
            visibleProperty().addListener(_ -> syncMotion());
        }
        setClip(clip);
        setMouseTransparent(true);
        setMinSize(0, 0);
        setTheme(theme, rounded);
    }

    void live(Preferences p) {
        accent = Color.web(Appearance.accent(p.theme(), p.accent()));
        moving = p.liveScenery() && p.motion() == Preferences.Motion.GLIDE;
        syncMotion();
    }

    private void syncMotion() {
        boolean active = moving && showing.getValue() && isVisible();
        sky.setVisible(active);
        if (active) breeze.play();
        else breeze.stop();
    }

    // Keep the terrain cached. Only transparent highlights move, at about 15 frames per second.
    private void drift() {
        if (getScene() == null || !sky.isVisible()) return;
        for (var parent = getParent(); parent != null; parent = parent.getParent()) {
            if (!parent.isVisible()) return;
        }
        double w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (sky.getWidth() != w) sky.setWidth(w);
        if (sky.getHeight() != h) sky.setHeight(h);
        double time = System.nanoTime() / 1e9;
        var g = sky.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        if (theme == Theme.GLASS) {
            // Only the reflected light moves. The glass contours are cached on the lower canvas.
            double r = Math.min(w, h) * .32;
            double x = w * (.77 + .12 * Math.sin(time * .42));
            double y = h * (.48 + .27 * Math.cos(time * .42));
            g.setGlobalAlpha(.075 + .03 * Math.cos(time * .75));
            g.setFill(new RadialGradient(0, 0, .5, .5, .5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, accent), new Stop(1, Color.TRANSPARENT)));
            g.fillOval(x - r, y - r, 2 * r, 2 * r);
            return;
        }
        if (size == Size.POSTER) {
            // The contour drawing stays cached. Only the small halo changes opacity.
            double r = Math.min(w, h) * .14;
            g.setGlobalAlpha(.09 + .06 * Math.sin(time * .9));
            g.setFill(new RadialGradient(0, 0, .5, .5, .5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, accent), new Stop(1, Color.TRANSPARENT)));
            g.fillOval(w * .63 - r, h * .355 - r, 2 * r, 2 * r);
            return;
        }
        int hour = java.time.LocalTime.now().getHour();
        Color light = hour < 6 || hour >= 21 ? Color.web("#161940")
                : hour < 9 || hour >= 17 ? Color.web("#FFAF69") : Color.web("#8FDEF7");
        g.setGlobalAlpha(.13 + Math.sin(time * .17) * .018);
        g.setFill(gradient(true, light, Color.TRANSPARENT));
        g.fillRect(0, 0, w, .65 * h);
        g.setFill(Color.WHITE);
        for (int i = 0; i < 24; i++) {
            double x = w * (.3 + (i * .618 % 1) * .44);
            double y = h * (.03 + (i * .377 % 1) * .19);
            double glint = Math.pow((1 + Math.sin(time * 1.45 + i * 2.17)) / 2, 4);
            g.setGlobalAlpha(.1 + glint * .72);
            g.fillOval(x - 1, y - 1, 2, 2);
            if (i % 3 == 1) {
                g.fillRect(x - 3 * glint, y - .5, 6 * glint, 1);
                g.fillRect(x - .5, y - 4 * glint, 1, 8 * glint);
            }
        }
        for (int i = 0; i < 3; i++) {
            double x = (time * (.006 + i * .001) + i * .39) % 1.4 - .2;
            double y = .14 + i * .055;
            g.setGlobalAlpha(.055);
            g.setFill(new RadialGradient(0, 0, .5, .5, .5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.WHITE), new Stop(1, Color.TRANSPARENT)));
            g.fillOval((x - .13) * w, y * h, .26 * w, .065 * h);
        }
        g.setFill(Color.WHITE);
        for (int i = 0; i < 30; i++) {
            double ripple = Math.sin(time * 1.65 + i * 2.3);
            double x = .52 + (i * .61 % 1 - .5) * .19 + .009 * ripple;
            double y = .699 + (i * .43 % 1) * .078;
            g.setGlobalAlpha(.16 + .14 * ripple);
            g.fillRect(w * x, h * y, w * (.021 + .012 * ripple), 1);
        }
    }

    void setTheme(Theme value, boolean soft) {
        if (theme == value && soft == rounded) return;
        lastWidth = 0;
        theme = value;
        if (size != Size.SWATCH) sky.getGraphicsContext2D().clearRect(0, 0, sky.getWidth(), sky.getHeight());
        rounded = soft;
        requestLayout();
    }

    private static LinearGradient gradient(boolean vertical, Color a, Color b) {
        return new LinearGradient(0, 0, vertical ? 0 : 1, vertical ? 1 : 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, a), new Stop(1, b));
    }

    /** Two families of contour lines leave the wordmark and the footer clear. */
    private void horizon(GraphicsContext g, double w, double h) {
        Color ink = accent == null ? Color.web(Appearance.accent(theme, Preferences.Accent.AUTO)) : accent;
        double x = w * .63, y = h * .355, r = Math.min(w, h) * .088;
        g.clearRect(0, 0, w, h);
        g.setFill(new RadialGradient(0, 0, x, y, 6 * r, false, CycleMethod.NO_CYCLE,
                new Stop(0, ink.deriveColor(0, 1, 1, .19)), new Stop(1, Color.TRANSPARENT)));
        g.fillRect(0, 0, w, h);
        g.setStroke(ink);
        g.setLineWidth(1);
        for (int i = 0; i < 3; i++) {
            double radius = r * (1 + .45 * i);
            g.setGlobalAlpha(.26 - .095 * i);
            g.strokeOval(x - radius, y - radius, 2 * radius, 2 * radius);
        }
        g.setGlobalAlpha(.95);
        g.setFill(gradient(true, ink, ink.deriveColor(0, 1, 1, .04)));
        g.fillOval(x - r * .61, y - r * .61, 1.22 * r, 1.22 * r);
        for (int i = 0; i < 34; i++) {
            double t = i / 33.0;
            g.setGlobalAlpha(.54 * (1 - t) + .045);
            g.beginPath();
            g.moveTo(0, h * (.32 + .33 * t));
            g.bezierCurveTo(.21*w, (.31+.18*t)*h, .31*w, (.59-.18*t)*h, .52*w, (.49+.12*t)*h);
            g.bezierCurveTo(.72*w, (.395+.42*t)*h, .85*w, (.24+.19*t)*h, w, (.29+.31*t)*h);
            g.stroke();
        }
        for (int i = 0; i < 31; i++) {
            double t = i / 30.0;
            g.setGlobalAlpha(i == 0 ? .95 : .68 * (1 - t) + .03);
            g.setLineWidth(i == 0 ? 1.6 : 1);
            g.beginPath();
            g.moveTo(0, h * (.52 + .22 * t));
            g.bezierCurveTo(.24*w, (.49+.38*t)*h, .27*w, (.305+.36*t)*h, .49*w, (.45+.19*t)*h);
            g.bezierCurveTo(.69*w, (.582+.04*t)*h, .8*w, (.56-.09*t)*h, w, (.42+.33*t)*h);
            g.stroke();
        }
        g.setGlobalAlpha(1);
    }

    // Leave the title area quiet. All curves are resampled at the current window size.
    private static void contours(GraphicsContext g, double w, double h, Color[] c) {
        g.setFill(gradient(false, c[7], c[5]));
        g.fillRect(0, 0, w, h);
        double x = w * .78, y = h * .37, radius = h * .17;
        g.setFill(new RadialGradient(0, 0, x, y, h * 1.4, false, CycleMethod.NO_CYCLE,
                new Stop(0, c[2].deriveColor(0, 1, 1, .38)), new Stop(1, Color.TRANSPARENT)));
        g.fillRect(0, 0, w, h);
        g.setFill(c[3]);
        g.fillOval(x-radius, y-radius, radius*2, radius*2);
        g.setLineWidth(.85);
        for (int i = 0; i < 32; i++) {
            double t = i / 31.0;
            g.beginPath();
            g.moveTo(0, h * .95);
            g.bezierCurveTo(w*.4, h*(1.4-t), w*.48, h*(.3+t), w*.61, h*(.65+.5*t));
            g.bezierCurveTo(w*.73, h*(.98+.4*t), w*.71, h*(.22+1.2*t), w*.84, h*(.41+.34*t));
            g.bezierCurveTo(w*.92, h*(.56+.25*t), w*.95, h*(.06+.21*t), w, h*(.12+.51*t));
            if (i == 0) {
                g.lineTo(w, h);
                g.lineTo(0, h);
                g.closePath();
                g.setFill(c[7]);
                g.fill();
            } else {
                g.setStroke(c[2].deriveColor(0, 1, 1, .56-.44*t));
                g.stroke();
            }
        }
        g.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, c[7]), new Stop(.36, c[7]), new Stop(.74, Color.TRANSPARENT)));
        g.fillRect(0, 0, w, h);
    }

    @Override protected void layoutChildren() {
        double w = getWidth(), h = getHeight();
        if (w < 1 || h < 1 || (lastWidth == w && lastHeight == h)) return;
        lastWidth = w;
        lastHeight = h;
        clip.setWidth(w);
        clip.setHeight(h);
        double radius = size == Size.POSTER ? 0 : size == Size.SWATCH ? 14 : rounded ? 32 : 8;
        clip.setArcWidth(radius);
        clip.setArcHeight(radius);
        canvas.setWidth(w);
        canvas.setHeight(h);
        var g = canvas.getGraphicsContext2D();
        if (theme == Theme.GLASS) {
            GlassArt.draw(g, w, h, size == Size.POSTER);
            return;
        }
        if (size == Size.POSTER) {
            horizon(g, w, h);
            return;
        }
        var random = new Random(9172);
        String[] palette = switch (theme) {
            case GLASS -> throw new IllegalStateException("Glass uses local artwork");
            case OBSIDIAN -> new String[]{"#0D1018","#343B50","#B6BDD5","#F9FCFF","#566070","#333D52","#222B39","#10141D"};
            case MIDNIGHT -> new String[]{"#06133B","#1F4197","#84C8FF","#FAFAFF","#506BC1","#304993","#172F6B","#0B1533"};
            case GRAPHITE -> new String[]{"#1E2027","#585E65","#CCCFD2","#FFF3D7","#746F71","#585257","#343640","#191C24"};
            case PEARL -> new String[]{"#123831","#317263","#B6E6D4","#F4FFE7","#5D9D8D","#326559","#244F49","#123831"};
            case EMERALD -> new String[]{"#092923","#0B6457","#84E7BA","#D2FFE7","#318672","#1C6758","#10483B","#0B2F29"};
            case AURORA -> new String[]{"#081A35", "#217884", "#A7F4D7", "#ECFFE1", "#347F86", "#185164", "#11364B", "#091E31"};
            case DUSK -> new String[]{"#1E163E", "#765993", "#F69BA3", "#FFE4C7", "#9C6494", "#603E77", "#372753", "#191431"};
            case GLACIER -> new String[]{"#224578", "#579BDD", "#D9F4FF", "#FFFFFF", "#8EBEE2", "#4278AE", "#254678", "#122443"};
            case SOLSTICE -> new String[]{"#632E52", "#DD6254", "#FFCF79", "#FFF7D7", "#D86B47", "#A5453B", "#62293A", "#301A31"};
        };
        Color[] c = java.util.Arrays.stream(palette).map(Color::web).toArray(Color[]::new);
        if (size == Size.BANNER) {
            contours(g, w, h, c);
            return;
        }
        double sunX = w * .54, sunY = h * .40;
        double radiusSun = Math.min(w, h) * .106;
        g.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, c[0]), new Stop(0.31, c[1]), new Stop(0.57, c[2]), new Stop(1, c[7])));
        g.fillRect(0, 0, w, h);
        g.setFill(new RadialGradient(0, 0, sunX, sunY, radiusSun * 3.7, false, CycleMethod.NO_CYCLE,
                new Stop(0, c[3].deriveColor(0, 1, 1, 0.62)), new Stop(1, Color.TRANSPARENT)));
        g.fillRect(0, 0, w, h);
        g.setFill(c[3]);
        for (int i = 0; i < 20; i++) {
            double x = w * random.nextDouble(), y = h * random.nextDouble() * .41;
            double d = random.nextDouble() * 1.8;
            g.setGlobalAlpha(.25 + .65 * random.nextDouble());
            g.fillOval(x, y, d, d);
            if (i % 24 == 0) {
                g.fillRect(x - 2, y, 5, 1);
                g.fillRect(x, y - 2, 1, 5);
            }
        }
        g.setGlobalAlpha(1);
        g.setStroke(c[3].deriveColor(0, 1, 1, .23));
        g.setLineWidth(.85);
        for (double scale : new double[]{1.24, 1.67, 2.52}) {
            double a = radiusSun * scale;
            g.strokeOval(sunX - a, sunY - a, a * 2, a * 2);
        }
        g.fillOval(sunX - radiusSun, sunY - radiusSun, 2 * radiusSun, 2 * radiusSun);
        double shore = h * .69;
        // Each silhouette has a different angular profile and small, deterministic rock edges.
        double[][] ridges = {
                {.43, .30, .41, .48, .35, .51, .54, .46, .31, .39, .22, .34, .41},
                {.35, .47, .36, .31, .46, .57, .56, .60, .51, .42, .46, .36, .22},
                {.33, .45, .51, .48, .57, .59, .64, .66, .63, .57, .52, .42, .44}};
        for (int layer = 0; layer < ridges.length; layer++) {
            double[] ridge = ridges[layer];
            g.setFill(gradient(true, c[layer + 4], c[layer + 4].interpolate(c[2], .24)));
            g.beginPath();
            g.moveTo(0, shore + 1);
            for (int x = 0; x <= (int) w + 1; x += 2) {
                double p = x / w * (ridge.length - 1);
                int k = Math.min((int) p, ridge.length - 2);
                double y = ridge[k] + (p - k) * (ridge[k + 1] - ridge[k]);
                y += Math.sin(x * .117 + layer) * .009 + Math.sin(x * .043 - layer) * .014 + random.nextDouble() * .01;
                g.lineTo(x, y * h);
            }
            g.lineTo(w, shore + 1);
            g.closePath();
            g.fill();
        }
        g.setFill(gradient(true, c[2], c[6]));
        g.fillRect(0, shore, w, h - shore);
        for (int i = 0; i < 50; i++) {
            double x = w * random.nextDouble(), y = random.nextDouble();
            g.setFill(Math.abs(x - sunX) < radiusSun * (1.2 - y) ? c[3] : c[5]);
            g.setGlobalAlpha(.12 + .33 * random.nextDouble());
            g.fillRect(x, shore + y * (h - shore), random.nextDouble() * w * .07, 1);
        }
        g.setGlobalAlpha(1);
        for (int side = 0; side < 2; side++) {
            g.save();
            if (side == 1) { g.translate(w, 0); g.scale(-1, 1); }
            double width = w * (side == 0 ? .63 : .40);
            g.setFill(c[7]);
            g.beginPath();
            g.moveTo(0, h);
            for (double x = 0; x <= width; x += 2) g.lineTo(x, bank(x / width, h));
            g.lineTo(width, h);
            g.fill();
            for (double x = 0; x < width * .90; x += 3 + random.nextDouble() * 12) {
                double height = (1 - x / width) * (.035 + .145 * random.nextDouble()) * h;
                pine(g, x, bank(x / width, h) + 2, height);
            }
            g.restore();
        }
    }

    private static double bank(double t, double h) {
        return h * (.6 + .27 * t + Math.sin(t * 10) * .015 + Math.sin(t * 25) * .009);
    }

    private static void pine(GraphicsContext g, double x, double base, double height) {
        g.fillRect(x - .011 * height, base - .85 * height, .022 * height, height * .86);
        for (int i = 0; i < 5; i++) {
            double y = base - height * (1 - i * .15), a = height * (.061 + i * .025);
            g.fillPolygon(new double[]{x, x - a, x, x + a},
                    new double[]{y, y + height * .32, y + height * .26, y + height * .32}, 4);
        }
    }
}
