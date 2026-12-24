package kg.ecla.shadowvault.controller;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javafx.animation.AnimationTimer;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.*;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.*;
import javafx.stage.Stage;
import kg.ecla.shadowvault.model.AccountMap.*;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.Motion;

/** Two bounded, viewport-sized layers. Idle animation never redraws the labels or grid. */
final class MapSurface extends Region implements AutoCloseable {
    private static final Color BLUE = Color.web("#64bcff"), LILAC = Color.web("#bc9aff"),
            GOLD = Color.web("#ffbe69"), RED = Color.web("#ff777e"), MINT = Color.web("#56dfbd");
    private static final Font TITLE = Font.font("Inter", FontWeight.SEMI_BOLD, 13);
    private static final Font LETTER = Font.font("Inter", FontWeight.SEMI_BOLD, 21);
    private final Canvas chart = new Canvas(), lights = new Canvas();
    private final Consumer<UUID> select;
    private final IntConsumer percent;
    private final Map<UUID, String> titles = new HashMap<>();
    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) { pulse(now); }
    };
    private MapDiagram diagram;
    private UUID selected, hovered;
    private Map<UUID, Integer> depth = Map.of();
    private boolean loss, fit = true, moved, continuous, glide, running;
    private double x, y, zoom = 1, targetX, targetY, targetZoom = 1, startX, startY, startZoom;
    private Point2D pressedAt, last;
    private long travelStart, lastFrame, waveStart;
    private double seconds;

    MapSurface(Consumer<UUID> select, Runnable open, IntConsumer percent) {
        this.select = select;
        this.percent = percent;
        setId("mapSurface");
        setMinSize(0, 0);
        setFocusTraversable(true);
        chart.setMouseTransparent(true);
        lights.setMouseTransparent(true);
        getChildren().addAll(chart, lights);
        setCursor(Cursor.OPEN_HAND);
        setOnMouseMoved(e -> hover(hit(e.getX(), e.getY())));
        setOnMouseExited(_ -> hover(null));
        setOnMousePressed(e -> {
            if (!e.isPrimaryButtonDown()) return;
            requestFocus();
            pressedAt = last = new Point2D(e.getX(), e.getY());
            moved = false;
        });
        setOnMouseDragged(e -> {
            if (!e.isPrimaryButtonDown() || last == null) return;
            var here = new Point2D(e.getX(), e.getY());
            if (!moved && here.distance(pressedAt) < 4) return;
            moved = true;
            hover(null);
            setCursor(Cursor.CLOSED_HAND);
            move(x + (last.getX() - here.getX()) / zoom, y + (last.getY() - here.getY()) / zoom, zoom, false);
            last = here;
        });
        setOnMouseReleased(e -> {
            if (last == null) return;
            last = null;
            var id = hit(e.getX(), e.getY());
            setCursor(id == null ? Cursor.OPEN_HAND : Cursor.HAND);
            if (!moved && id != null) {
                select.accept(id);
                if (e.getClickCount() == 2) open.run();
            }
        });
        setOnScroll(e -> {
            if (e.getDeltaY() != 0) {
                zoom(Math.pow(1.14, Math.signum(e.getDeltaY())), e.getX(), e.getY());
                e.consume();
            }
        });
        setOnKeyPressed(e -> {
            if (selected == null || e.isShortcutDown()) return;
            switch (e.getCode()) {
                case RIGHT, DOWN -> step(1);
                case LEFT, UP -> step(-1);
                case ENTER -> open.run();
                case EQUALS, PLUS, ADD -> zoom(1.2);
                case MINUS, SUBTRACT -> zoom(1 / 1.2);
                case DIGIT0, HOME -> fit();
                default -> { return; }
            }
            e.consume();
        });
        disabledProperty().addListener(_ -> animate());
        sceneProperty().addListener(_ -> animate());
    }

    void appearance(Preferences p) {
        glide = p.motion() == Motion.GLIDE;
        continuous = glide && p.liveScenery();
        if (!glide && travelStart != 0) finishMove();
        if (!glide) waveStart = 0;
        if (!continuous) clearLights();
        animate();
    }

    void display(MapDiagram d) {
        diagram = d;
        titles.clear();
        Text measure = new Text();
        measure.setFont(TITLE);
        d.names().forEach((id, value) -> {
            String s = value;
            measure.setText(s);
            while (measure.getLayoutBounds().getWidth() > 126 && !s.isEmpty()) {
                s = s.substring(0, s.offsetByCodePoints(s.length(), -1));
                measure.setText(s + "…");
            }
            titles.put(id, measure.getText());
        });
        hovered = null;
        fit = true;
        resizeMap(false);
    }

    void mark(UUID id, boolean simulate, Map<UUID, Integer> impact, boolean center) {
        selected = id;
        loss = simulate;
        depth = impact;
        waveStart = glide && id != null ? System.nanoTime() : 0;
        setAccessibleText(id == null ? "No accounts" : diagram.names().get(id)
                + ". Arrow keys to browse, Enter to open, 0 to fit.");
        draw();
        animate();
        if (id != null) {
            var p = diagram.points().get(id);
            if (!loss && (center || Math.abs((p.getX() - x) * zoom) + 35 > getWidth() / 2
                    || Math.abs((p.getY() - y) * zoom) + 35 > getHeight() / 2))
                move(p.getX(), p.getY(), Math.max(1, zoom), true);
        }
    }

    private void step(int delta) {
        var order = diagram.order();
        UUID next = order.get(Math.floorMod(order.indexOf(selected) + delta, order.size()));
        select.accept(next);
        if (zoom < .5) {
            var p = diagram.points().get(next);
            move(p.getX(), p.getY(), 1, true);
        }
    }

    private void hover(UUID id) {
        if (Objects.equals(hovered, id)) return;
        hovered = id;
        setCursor(id == null ? Cursor.OPEN_HAND : Cursor.HAND);
        draw();
    }

    private UUID hit(double sx, double sy) {
        if (diagram == null) return null;
        var p = new Point2D(x + (sx - getWidth() / 2) / zoom, y + (sy - getHeight() / 2) / zoom);
        for (var entry : diagram.points().entrySet()) {
            var d = p.subtract(entry.getValue());
            if (d.magnitude() <= 34 || Math.abs(d.getX()) <= 54 && Math.abs(d.getY() - labelY(entry.getValue())) <= 14)
                return entry.getKey();
        }
        return null;
    }

    @Override protected void layoutChildren() {
        if (chart.getWidth() == getWidth() && chart.getHeight() == getHeight()) return;
        for (Canvas layer : List.of(chart, lights)) {
            layer.setWidth(getWidth());
            layer.setHeight(getHeight());
        }
        resizeMap(false);
    }

    void fit() { fit = true; resizeMap(true); }

    private double fitZoom() {
        return diagram == null ? 1 : Math.max(.02, Math.min(1.22,
                Math.min(getWidth() / diagram.width(), getHeight() / diagram.height())));
    }

    private void resizeMap(boolean smooth) {
        if (fit && diagram != null && getWidth() > 0 && getHeight() > 0) {
            move(0, 0, fitZoom(), smooth);
            fit = true;
        } else draw();
    }

    void zoom(double ratio) { zoom(ratio, getWidth() / 2, getHeight() / 2); }

    private void zoom(double ratio, double sx, double sy) {
        double next = Math.clamp(targetZoom * ratio, Math.min(.4, fitZoom()), 2.6);
        double delta = 1 / targetZoom - 1 / next;
        move(targetX + (sx - getWidth() / 2) * delta, targetY + (sy - getHeight() / 2) * delta, next, true);
    }

    private void move(double cx, double cy, double scale, boolean smooth) {
        fit = false;
        targetX = cx;
        targetY = cy;
        targetZoom = scale;
        if (smooth && glide) {
            startX = x;
            startY = y;
            startZoom = zoom;
            travelStart = System.nanoTime();
        } else finishMove();
        animate();
    }

    private void finishMove() {
        travelStart = 0;
        x = targetX;
        y = targetY;
        zoom = targetZoom;
        draw();
    }

    private void animate() {
        boolean active = getScene() != null && !isDisabled() && diagram != null
                && (travelStart != 0 || waveStart != 0 || continuous && selected != null);
        if (running == active) return;
        running = active;
        if (active) timer.start();
        else {
            timer.stop();
            clearLights();
        }
    }

    private void clearLights() {
        var g = lights.getGraphicsContext2D();
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, getWidth(), getHeight());
    }

    private void pulse(long now) {
        if (now - lastFrame < 30_000_000L && travelStart == 0) return;
        if (getScene().getWindow() instanceof Stage stage && (stage.isIconified() || !stage.isShowing())) return;
        lastFrame = now;
        seconds = now / 1e9;
        if (waveStart != 0 && System.nanoTime() - waveStart > (loss ? 1_500_000_000L : 420_000_000L)) {
            waveStart = 0;
            animate();
        }
        if (travelStart == 0) { drawLights(); return; }
        double t = Math.clamp((System.nanoTime() - travelStart) / 275e6, 0, 1);
        if (t == 1) { finishMove(); animate(); return; }
        double k = 1 - Math.pow(1 - t, 3);
        x = startX + k * (targetX - startX);
        y = startY + k * (targetY - startY);
        zoom = startZoom + k * (targetZoom - startZoom);
        draw();
    }

    private GraphicsContext world(Canvas layer) {
        var g = layer.getGraphicsContext2D();
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, getWidth(), getHeight());
        g.translate(getWidth() / 2 - x * zoom, getHeight() / 2 - y * zoom);
        g.scale(zoom, zoom);
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        return g;
    }

    private void draw() {
        if (diagram == null || getWidth() < 1 || getHeight() < 1) return;
        percent.accept((int) Math.round(zoom * 100));
        var g = world(chart);
        double gap = 24 / Math.min(1, zoom), w = getWidth() / (2 * zoom), h = getHeight() / (2 * zoom);
        g.setFill(Color.rgb(165, 199, 255, .17));
        for (double i = Math.ceil((x - w) / gap) * gap; i <= x + w; i += gap)
            for (double j = Math.ceil((y - h) / gap) * gap; j <= y + h; j += gap)
                g.fillOval(i, j, 1.6 / zoom, 1.6 / zoom);
        g.setStroke(Color.rgb(152, 196, 255, .09));
        g.setLineWidth(1 / zoom);
        for (int r : new int[]{114, 204, 302}) g.strokeOval(-r, -r, r * 2, r * 2);
        for (var route : diagram.routes()) edge(g, route);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        for (var id : diagram.order()) {
            var p = diagram.points().get(id);
            if (Math.abs(p.getX() - x) < w + 78 && Math.abs(p.getY() - y) < h + 70) node(g, id, p);
        }
        if (continuous || waveStart != 0) drawLights();
    }

    private boolean highlighted(Link link) {
        return !loss || (selected.equals(link.provider()) || depth.containsKey(link.provider())) && depth.containsKey(link.account());
    }

    private Color color(Link link) {
        return loss && highlighted(link) ? GOLD : link.kind() == Kind.SIGN_IN ? BLUE : LILAC;
    }

    private void edge(GraphicsContext g, MapDiagram.Route r) {
        var a = r.from();
        var b = r.to();
        var c = r.control();
        var color = color(r.link());
        g.save();
        if (!highlighted(r.link())) g.setGlobalAlpha(.16);
        g.beginPath();
        g.moveTo(a.getX(), a.getY());
        g.quadraticCurveTo(c.getX(), c.getY(), b.getX(), b.getY());
        g.setStroke(tint(color, .085));
        g.setLineWidth(7);
        g.stroke();
        g.setLineWidth(1.7);
        g.setStroke(tint(color, .9));
        if (r.link().kind() == Kind.RECOVERY) g.setLineDashes(5, 6);
        g.stroke();
        g.translate(b.getX(), b.getY());
        g.rotate(Math.toDegrees(Math.atan2(b.getY() - c.getY(), b.getX() - c.getX())));
        g.setFill(color);
        g.fillPolygon(new double[]{1,-10,-7,-10}, new double[]{0,-5,0,5}, 4);
        g.restore();
    }

    private static Color tint(Color color, double alpha) { return color.deriveColor(0, 1, 1, alpha); }

    private static int labelY(Point2D point) { return point.getY() < -70 ? -49 : 49; }

    private void node(GraphicsContext g, UUID id, Point2D p) {
        boolean active = id.equals(selected), alert = diagram.data().finding(id) != null;
        boolean dim = loss && !active && !depth.containsKey(id);
        boolean hot = id.equals(hovered);
        Color rim = loss && active ? RED : loss && !dim ? GOLD : active || hot ? BLUE : Color.web("#9baeca");
        g.save();
        g.translate(p.getX(), p.getY());
        if (dim && !hot) g.setGlobalAlpha(.38);
        if (active || hot || loss && !dim) {
            g.setFill(new RadialGradient(0, 0, 0, 0, 74, false, CycleMethod.NO_CYCLE,
                    new Stop(0, tint(rim, active ? .42 : .29)), new Stop(1, Color.TRANSPARENT)));
            g.fillOval(-74,-74,148,148);
            g.setStroke(tint(rim, .6));
            g.setLineWidth(1);
            g.strokeOval(-35, -35, 70, 70);
        }
        g.setFill(new LinearGradient(0,0,.24,1,true,CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#161d29").interpolate(rim, active ? .5 : .28)),
                new Stop(.57, Color.web("#131923")), new Stop(1, Color.web("#253044"))));
        g.fillOval(-28,-28,56,56);
        g.setLineWidth(1.5);
        g.setStroke(new LinearGradient(0,0,.3,1,true,CycleMethod.NO_CYCLE,
                new Stop(0, rim.brighter()), new Stop(.7, tint(rim, .35)), new Stop(1, rim)));
        g.strokeOval(-28,-28,56,56);
        String title = diagram.data().account(id).title();
        var symbol = ItemCells.symbolFor(title, false);
        g.setFill(Color.WHITE);
        if (symbol == null) {
            g.setFont(LETTER);
            g.fillText(ItemCells.initial(title), 0, 0);
        } else {
            g.save();
            g.translate(-11, -11);
            g.scale(1.375, 1.375);
            g.setStroke(Color.WHITE);
            g.setLineWidth(1.45);
            g.beginPath();
            g.appendSVGPath(symbol.path());
            g.stroke();
            g.restore();
        }
        g.setFill(Color.web("#0b1019"));
        g.fillOval(11, 10, 20, 20);
        g.setFill(alert ? GOLD : MINT);
        g.fillOval(13, 12, 16, 16);
        g.setStroke(Color.web("#0b1019"));
        g.setLineWidth(1.85);
        if (alert) { g.strokeLine(21,16,21,20); g.strokeLine(21,23,21,23.1); }
        else { g.strokeLine(17.5,20,20,22.5); g.strokeLine(20,22.5,24.5,17.5); }
        if (zoom > .46 || active || hot) {
            g.setFont(zoom < .88 ? Font.font("Inter", FontWeight.SEMI_BOLD, Math.min(17, 11.5 / zoom)) : TITLE);
            g.setLineWidth(3);
            g.setStroke(Color.rgb(10, 14, 22, .95));
            g.strokeText(titles.get(id), 0, labelY(p));
            g.setFill(active || hot ? Color.WHITE : Color.web("#dce6fa"));
            g.fillText(titles.get(id), 0, labelY(p));
        }
        g.restore();
    }

    private void drawLights() {
        var g = world(lights);
        if (selected == null) return;
        var point = diagram.points().get(selected);
        if (point == null) return;
        if (waveStart != 0) {
            double elapsed = (System.nanoTime() - waveStart) / 1e6;
            wave(g, point, elapsed, loss ? RED : BLUE);
            if (loss) depth.forEach((id, steps) ->
                    wave(g, diagram.points().get(id), elapsed - Math.min(1080, steps * 175), GOLD));
        }
        if (!continuous) return;
        g.setStroke(loss ? RED : BLUE);
        g.setLineWidth(2.5);
        g.strokeArc(point.getX() - 35, point.getY() - 35, 70, 70, -seconds * 38 % 360, 62, ArcType.OPEN);
        for (var r : diagram.routes()) {
            if (!highlighted(r.link()) || !loss && !r.link().provider().equals(selected) && !r.link().account().equals(selected)) continue;
            var p = r.at((seconds / 2.8 + (r.link().hashCode() & 255) / 256.) % 1);
            g.setFill(tint(color(r.link()), .24));
            g.fillOval(p.getX() - 6, p.getY() - 6, 12, 12);
            g.setFill(Color.WHITE);
            g.fillOval(p.getX() - 2, p.getY() - 2, 4, 4);
        }
    }

    private static void wave(GraphicsContext g, Point2D p, double millis, Color color) {
        if (millis < 0 || millis > 420) return;
        double t = millis / 420;
        double r = 31 + 23 * (1 - (1 - t) * (1 - t));
        g.setLineWidth(1.8);
        g.setStroke(tint(color, .85 * (1 - t)));
        g.strokeOval(p.getX() - r, p.getY() - r, r * 2, r * 2);
    }

    @Override public void close() {
        timer.stop();
        diagram = null;
        depth = Map.of();
        titles.clear();
    }
}
