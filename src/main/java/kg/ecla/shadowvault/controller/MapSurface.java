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
import static kg.ecla.shadowvault.controller.MapArt.*;
import javafx.stage.Stage;
import kg.ecla.shadowvault.model.AccountMap.*;
import kg.ecla.shadowvault.model.Preferences;
import kg.ecla.shadowvault.model.Preferences.Motion;

/** A fixed sky, a graph and a lightweight moving light layer. All three are viewport-sized. */
final class MapSurface extends Region implements AutoCloseable {
    private final Canvas sky = new Canvas(), chart = new Canvas(), lights = new Canvas();
    private final Consumer<UUID> select;
    private final IntConsumer percent;
    private final Map<UUID, Badge> badges = new HashMap<>();
    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) { pulse(now); }
    };
    private MapDiagram overview, diagram;
    private Map<UUID, Point2D> starts = Map.of();
    private Set<UUID> departing = Set.of();
    private List<MapDiagram.Route> flows = List.of();
    private Set<Link> trail = Set.of();
    private Map<UUID, Link> parents = Map.of();
    private boolean focused;
    private int lastPercent;
    private double blend = 1;
    private long layoutStart;
    private UUID selected, hovered, pressedAccount;
    private Map<UUID, Integer> depth = Map.of();
    private boolean loss, fit = true, moved, continuous, glide, running;
    private double x, y, zoom = 1, targetX, targetY, targetZoom = 1, startX, startY, startZoom;
    private Point2D pressedAt, last;
    private long travelStart, waveStart;
    private double travelDuration;
    private double seconds;

    MapSurface(Consumer<UUID> select, Runnable open, IntConsumer percent) {
        this.select = select;
        this.percent = percent;
        setId("mapSurface");
        setMinSize(0, 0);
        setFocusTraversable(true);
        sky.setMouseTransparent(true);
        chart.setMouseTransparent(true);
        lights.setMouseTransparent(true);
        getChildren().addAll(sky, chart, lights);
        setCursor(Cursor.OPEN_HAND);
        setOnMouseMoved(e -> hover(hit(e.getX(), e.getY())));
        setOnMouseExited(_ -> hover(null));
        setOnMousePressed(e -> {
            if (!e.isPrimaryButtonDown() || selected == null) return;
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
            if (!moved && e.getClickCount() == 2 && selected != null) {
                if (pressedAccount != null && pressedAccount.equals(selected)) open.run();
            } else if (!moved) {
                pressedAccount = id;
                if (id != null) select.accept(id);
            }
        });
        setOnScroll(e -> {
            if (selected != null && e.getDeltaY() != 0) {
                double amount = Math.clamp(e.getDeltaY() / 40, -3, 3);
                zoom(Math.pow(1.14, amount), e.getX(), e.getY());
                e.consume();
            }
        });
        setOnZoom(e -> {
            if (selected != null) zoom(e.getZoomFactor(), e.getX(), e.getY());
            e.consume();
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
        if (!glide) {
            waveStart = 0;
            finishLayout();
            draw();
        }
        if (!continuous) clearLights();
        animate();
    }

    void display(MapDiagram d) {
        overview = diagram = d;
        selected = hovered = pressedAccount = null;
        loss = false;
        depth = Map.of();
        parents = Map.of();
        trail = Set.of();
        flows = List.of();
        badges.clear();
        Text measure = new Text();
        d.names().forEach((id, value) -> badges.put(id, Badge.make(d.data().account(id).title(), value, measure)));
        reflow(null);
        fit = true;
        resizeMap(false);
    }

    void mark(UUID id, boolean simulate, List<Impact> impact, boolean center, boolean focusMode) {
        selected = id;
        loss = simulate;
        hovered = null;
        trail = Set.of();
        depth = new HashMap<>();
        parents = new HashMap<>();
        for (var path : impact) {
            depth.put(path.id(), path.steps());
            parents.put(path.id(), path.via());
        }
        focused = id != null && focusMode && !loss;
        var next = focused ? overview.focus(id) : overview;
        boolean changing = next != diagram;
        if (changing) {
            reflow(next);
            diagram = next;
        }
        flows = diagram.routes().stream().filter(r -> loss ? highlighted(r.link()) :
                r.link().provider().equals(id) || r.link().account().equals(id)).toList();
        waveStart = glide && id != null ? System.nanoTime() : 0;
        setAccessibleText(id == null ? "No accounts" : diagram.names().get(id)
                + ". Arrow keys to browse, Enter to open, 0 to fit.");
        if (changing || loss) fit();
        else if (id != null) {
            var p = diagram.points().get(id);
            if (center || !fit && (Math.abs((p.getX() - x) * zoom) + 60 > getWidth() / 2
                    || Math.abs((p.getY() - y) * zoom) + 60 > getHeight() / 2))
                move(p.getX(), p.getY(), Math.max(1, zoom), true);
        }
        draw();
        animate();
    }

    private void reflow(MapDiagram next) {
        if (!glide) {
            finishLayout();
            return;
        }
        // If the user changes direction mid-flight, continue from the frame already on screen.
        var from = new HashMap<UUID, Point2D>();
        var leaving = new HashSet<UUID>();
        if (next != null) {
            for (var id : diagram.order()) {
                if (next.points().containsKey(id)) from.put(id, position(id));
                else if (diagram.order().size() <= 150) {
                    from.put(id, position(id));
                    leaving.add(id);
                }
            }
        }
        starts = from;
        departing = leaving;
        layoutStart = System.nanoTime();
        blend = 0;
    }

    private void finishLayout() {
        starts = Map.of();
        departing = Set.of();
        layoutStart = 0;
        blend = 1;
    }

    private Point2D position(UUID id) {
        var end = diagram.points().get(id);
        if (blend == 1) return end;
        var start = starts.getOrDefault(id, end.multiply(.82));
        return start.interpolate(end, blend);
    }

    private void step(int delta) {
        var order = diagram.order();
        UUID next = order.get(Math.floorMod(order.indexOf(selected) + delta, order.size()));
        select.accept(next);
        if (!focused && zoom < .5) {
            var p = diagram.points().get(next);
            move(p.getX(), p.getY(), 1, true);
        }
    }

    void hover(UUID id) {
        if (Objects.equals(hovered, id)) return;
        hovered = id;
        var path = new HashSet<Link>();
        if (loss && id != null) {
            for (var step = parents.get(id); step != null; step = parents.get(step.provider())) path.add(step);
        }
        trail = path;
        setCursor(id == null ? Cursor.OPEN_HAND : Cursor.HAND);
        draw();
    }

    private UUID hit(double sx, double sy) {
        if (diagram == null) return null;
        var p = new Point2D(x + (sx - getWidth() / 2) / zoom, y + (sy - getHeight() / 2) / zoom);
        for (var entry : diagram.points().entrySet()) {
            Point2D at = position(entry.getKey());
            var d = p.subtract(at);
            if (d.magnitude() <= 34 || Math.abs(d.getX()) <= 65
                    && Math.abs(d.getY() - labelY(at, entry.getKey().equals(selected))) <= 14)
                return entry.getKey();
        }
        return null;
    }

    @Override protected void layoutChildren() {
        if (chart.getWidth() == getWidth() && chart.getHeight() == getHeight()) return;
        for (Canvas layer : List.of(sky, chart, lights)) {
            layer.setWidth(getWidth());
            layer.setHeight(getHeight());
        }
        MapArt.sky(sky.getGraphicsContext2D(), getWidth(), getHeight());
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
        if (smooth && glide && (x != cx || y != cy || zoom != scale)) {
            startX = x;
            startY = y;
            startZoom = zoom;
            travelDuration = layoutStart == 0 ? 260e6 : 460e6;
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
                && (travelStart != 0 || layoutStart != 0 || waveStart != 0 || continuous && selected != null);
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
        if (getScene().getWindow() instanceof Stage stage && (stage.isIconified() || !stage.isShowing())) return;
        seconds = now / 1e9;
        long clock = System.nanoTime();
        boolean repaint = layoutStart != 0 || travelStart != 0;
        if (layoutStart != 0) {
            double t = Math.clamp((clock - layoutStart) / 460e6, 0, 1);
            blend = t * t * (3 - 2 * t);
            if (t == 1) finishLayout();
        }
        if (waveStart != 0 && clock - waveStart > (loss ? 1_750_000_000L : 570_000_000L)) waveStart = 0;
        if (travelStart != 0) {
            double t = Math.clamp((clock - travelStart) / travelDuration, 0, 1);
            double k = travelDuration == 260e6 ? 1 - Math.pow(1 - t, 3) : t * t * (3 - 2 * t);
            // Interpolate the projected translation. A point under the wheel stays at the cursor.
            zoom = startZoom + k * (targetZoom - startZoom);
            x = (startX * startZoom * (1 - k) + targetX * targetZoom * k) / zoom;
            y = (startY * startZoom * (1 - k) + targetY * targetZoom * k) / zoom;
            if (t == 1) {
                x = targetX;
                y = targetY;
                zoom = targetZoom;
                travelStart = 0;
            }
        }
        if (repaint) draw();
        else drawLights();
        animate();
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
        int value = (int) Math.round(zoom * 100);
        if (lastPercent != value) percent.accept(lastPercent = value);
        var g = world(chart);
        double w = getWidth() / (2 * zoom), h = getHeight() / (2 * zoom);
        orbits(g, zoom, focused);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        for (var route : diagram.routes()) edge(g, moving(route));
        if (focused && zoom > .75 && diagram.routes().size() <= 5 && blend > .7) {
            for (var route : diagram.routes()) {
                if (tagged(route.link())) {
                    var mid = moving(route).at(.5);
                    routeTag(g, mid, route.link().kind(), color(route.link()), Math.min(1, (blend - .7) / .3));
                }
            }
        }
        for (var id : departing) {
            var point = starts.get(id);
            double fade = Math.max(0, 1 - blend * 2.4);
            if (fade == 0) break;
            g.save();
            g.translate(point.getX(), point.getY());
            g.setGlobalAlpha(fade);
            g.scale(.8 + .2 * fade, .8 + .2 * fade);
            medallion(g, badges.get(id), zoom, false, false, diagram.data().finding(id) != null, false, 0, 0);
            g.restore();
        }
        for (var id : diagram.order()) {
            if (id.equals(selected)) continue;
            var p = position(id);
            if (Math.abs(p.getX() - x) < w + 86 && Math.abs(p.getY() - y) < h + 80) node(g, id, p);
        }
        if (selected != null) node(g, selected, position(selected));
        if (continuous || waveStart != 0) drawLights();
    }

    private MapDiagram.Route moving(MapDiagram.Route r) {
        if (blend == 1) return r;
        var a = position(r.link().provider()).subtract(diagram.points().get(r.link().provider()));
        var b = position(r.link().account()).subtract(diagram.points().get(r.link().account()));
        return new MapDiagram.Route(r.link(), r.from().add(a), r.control().add(a.midpoint(b)), r.to().add(b));
    }

    private boolean highlighted(Link link) {
        return !loss || (selected.equals(link.provider()) || depth.containsKey(link.provider())) && depth.containsKey(link.account());
    }

    private Color color(Link link) {
        return loss && highlighted(link) ? GOLD : link.kind() == Kind.SIGN_IN ? BLUE : LILAC;
    }

    private boolean hot(Link link) {
        return loss ? trail.contains(link) : link.provider().equals(hovered) || link.account().equals(hovered);
    }

    private boolean tagged(Link link) {
        if (!focused || zoom <= .75 || diagram.routes().size() > 5) return false;
        var id = link.provider().equals(selected) ? link.account() : link.provider();
        return diagram.routes().stream().noneMatch(r -> !r.link().equals(link)
                && (r.link().provider().equals(id) || r.link().account().equals(id)));
    }

    private void edge(GraphicsContext g, MapDiagram.Route r) {
        var link = r.link();
        var a = r.from();
        var b = r.to();
        var c = r.control();
        var color = color(link);
        boolean hot = hot(link);
        g.save();
        double alpha = !highlighted(link) ? .14 : !hot && (!trail.isEmpty() || !loss && hovered != null) ? .35 : 1;
        g.setGlobalAlpha(blend * alpha);
        g.beginPath();
        g.moveTo(a.getX(), a.getY());
        g.quadraticCurveTo(c.getX(), c.getY(), b.getX(), b.getY());
        g.setStroke(tint(color, hot ? .14 : .055));
        g.setLineWidth(hot ? 11 : 7);
        g.stroke();
        g.setLineWidth(hot ? 2.45 : 1.55);
        g.setStroke(new LinearGradient(a.getX(), a.getY(), b.getX(), b.getY(), false, CycleMethod.NO_CYCLE,
                new Stop(0, tint(color, hot ? .95 : .55)), new Stop(.9, color)));
        if (link.kind() == Kind.RECOVERY) g.setLineDashes(4, 5);
        g.stroke();
        g.translate(b.getX(), b.getY());
        g.rotate(Math.toDegrees(Math.atan2(b.getY() - c.getY(), b.getX() - c.getX())));
        if (link.account().equals(selected)) g.translate(-9, 0);
        g.setFill(color);
        g.fillPolygon(new double[]{1,-10,-7,-10}, new double[]{0,-5,0,5}, 4);
        g.restore();
    }

    private void node(GraphicsContext g, UUID id, Point2D p) {
        boolean active = id.equals(selected), hot = id.equals(hovered);
        int steps = depth.getOrDefault(id, 0);
        var badge = badges.get(id);
        g.save();
        double alpha = loss && !active && !hot && steps == 0 ? .31 : 1;
        if (blend < 1 && !starts.containsKey(id))
            alpha *= .12 + .88 * blend;
        g.setGlobalAlpha(alpha);
        g.translate(p.getX(), p.getY());
        medallion(g, badge, zoom, active, hot, diagram.data().finding(id) != null, loss, steps, blend);
        caption(g, badge, labelY(p, active), active, hot, zoom, loss ? active ? RED : GOLD : BLUE);
        g.restore();
    }

    private void drawLights() {
        var g = world(lights);
        if (selected == null) return;
        var point = position(selected);
        if (waveStart != 0) {
            double elapsed = (System.nanoTime() - waveStart) / 1e6;
            wave(g, point, elapsed, loss ? RED : BLUE);
            if (loss) depth.forEach((id, steps) ->
                    wave(g, position(id), elapsed - Math.min(1180, steps * 225), GOLD));
        }
        if (!continuous) return;
        g.setGlobalAlpha(blend);
        Color accent = loss ? RED : BLUE;
        double angle = -seconds * 34 % 360;
        g.setStroke(accent);
        g.setLineWidth(1.9);
        g.strokeArc(point.getX() - 40, point.getY() - 40, 80, 80, angle, 62, ArcType.OPEN);
        g.setStroke(tint(accent, .66));
        g.strokeArc(point.getX() - 40, point.getY() - 40, 80, 80, angle + 180, 21, ArcType.OPEN);
        for (var route : flows) {
            if (!trail.isEmpty() && !hot(route.link())) continue;
            var r = moving(route);
            double t = (seconds / 3.1 + (r.link().hashCode() & 255) / 256.) % 1;
            var p = r.at(t);
            if (Math.abs(p.getX() - x) * zoom > getWidth() / 2 + 40
                    || Math.abs(p.getY() - y) * zoom > getHeight() / 2 + 40) continue;
            double fade = Math.min(1, Math.min(t, 1 - t) * 10);
            if (tagged(r.link())) {
                var mid = r.at(.5);
                double dx = Math.abs(mid.getX() - p.getX());
                double dy = Math.abs(mid.getY() - p.getY());
                fade *= Math.clamp(Math.max((dx - 36) / 14, (dy - 13) / 12), 0, 1);
                if (fade == 0) continue;
            }
            var color = color(r.link());
            g.setLineWidth(2.25);
            var last = p;
            for (int i = 1; i <= 8; i++) {
                var tail = r.at(Math.max(0, t - i * .018));
                g.setStroke(tint(color, (9 - i) * .105 * fade));
                g.strokeLine(last.getX(), last.getY(), tail.getX(), tail.getY());
                last = tail;
            }
            g.setFill(tint(color, .2 * fade));
            g.fillOval(p.getX() - 5, p.getY() - 5, 10, 10);
            g.setFill(tint(Color.WHITE, fade));
            g.fillOval(p.getX() - 2, p.getY() - 2, 4, 4);
        }
        g.setGlobalAlpha(1);
    }

    private static void wave(GraphicsContext g, Point2D p, double millis, Color color) {
        if (millis < 0 || millis > 570) return;
        double t = millis / 570;
        double r = 32 + 26 * (1 - (1 - t) * (1 - t));
        g.setLineWidth(1.55);
        g.setStroke(tint(color, .78 * (1 - t)));
        g.strokeOval(p.getX() - r, p.getY() - r, r * 2, r * 2);
    }

    @Override public void close() {
        timer.stop();
        overview = diagram = null;
        finishLayout();
        depth = Map.of();
        parents = Map.of();
        flows = List.of();
        trail = Set.of();
        badges.clear();
    }
}
